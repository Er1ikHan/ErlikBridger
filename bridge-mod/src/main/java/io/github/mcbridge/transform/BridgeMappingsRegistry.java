package io.github.mcbridge.transform;

import org.objectweb.asm.Opcodes;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Central mapping table targeting Minecraft 26.3 + Fabric Loader 0.20.1 / Fabric API 0.166.2+26.3.
 * Combines optional external Tiny v2 mappings (for intermediary 1.20.x–1.21.11 mods) with verified
 * 26.2 -> 26.3 core/RenderPearl/authlib/Fabric API/runtime-shim redirects.
 */
public final class BridgeMappingsRegistry {

    public record MemberKey(String owner, String name, String desc) {}

    public record MethodRedirect(
            int opcode,
            String owner,
            String name,
            String desc,
            boolean isInterface
    ) {}

    public record FieldRedirect(String owner, String name, String desc) {}

    public record DyedFieldAccess(String owner, String collectionField, String accessorMethod, String targetType) {}

    private static final Map<String, String> DYE_PREFIX_TO_ACCESSOR = Map.ofEntries(
            Map.entry("WHITE_", "white"),
            Map.entry("ORANGE_", "orange"),
            Map.entry("MAGENTA_", "magenta"),
            Map.entry("LIGHT_BLUE_", "lightBlue"),
            Map.entry("YELLOW_", "yellow"),
            Map.entry("LIME_", "lime"),
            Map.entry("PINK_", "pink"),
            Map.entry("GRAY_", "gray"),
            Map.entry("LIGHT_GRAY_", "lightGray"),
            Map.entry("CYAN_", "cyan"),
            Map.entry("PURPLE_", "purple"),
            Map.entry("BLUE_", "blue"),
            Map.entry("BROWN_", "brown"),
            Map.entry("GREEN_", "green"),
            Map.entry("RED_", "red"),
            Map.entry("BLACK_", "black")
    );

    private static final Map<String, String> BLOCK_DYED_COLLECTIONS = Map.ofEntries(
            Map.entry("BED", "BED"),
            Map.entry("WOOL", "WOOL"),
            Map.entry("WOOL_STAIRS", "WOOL_STAIRS"),
            Map.entry("WOOL_SLAB", "WOOL_SLAB"),
            Map.entry("STAINED_GLASS", "STAINED_GLASS"),
            Map.entry("TERRACOTTA", "DYED_TERRACOTTA"),
            Map.entry("STAINED_GLASS_PANE", "STAINED_GLASS_PANE"),
            Map.entry("CARPET", "CARPET"),
            Map.entry("BANNER", "BANNER"),
            Map.entry("WALL_BANNER", "WALL_BANNER"),
            Map.entry("SHULKER_BOX", "DYED_SHULKER_BOX"),
            Map.entry("GLAZED_TERRACOTTA", "GLAZED_TERRACOTTA"),
            Map.entry("CONCRETE", "CONCRETE"),
            Map.entry("CONCRETE_STAIRS", "CONCRETE_STAIRS"),
            Map.entry("CONCRETE_SLAB", "CONCRETE_SLAB"),
            Map.entry("CONCRETE_POWDER", "CONCRETE_POWDER"),
            Map.entry("CANDLE", "DYED_CANDLE"),
            Map.entry("CANDLE_CAKE", "DYED_CANDLE_CAKE")
    );

    private static final Map<String, String> ITEM_DYED_COLLECTIONS = Map.ofEntries(
            Map.entry("WOOL", "WOOL"),
            Map.entry("WOOL_STAIRS", "WOOL_STAIRS"),
            Map.entry("WOOL_SLAB", "WOOL_SLAB"),
            Map.entry("TERRACOTTA", "DYED_TERRACOTTA"),
            Map.entry("CARPET", "CARPET"),
            Map.entry("STAINED_GLASS", "STAINED_GLASS"),
            Map.entry("STAINED_GLASS_PANE", "STAINED_GLASS_PANE"),
            Map.entry("SHULKER_BOX", "DYED_SHULKER_BOX"),
            Map.entry("GLAZED_TERRACOTTA", "GLAZED_TERRACOTTA"),
            Map.entry("CONCRETE", "CONCRETE"),
            Map.entry("CONCRETE_STAIRS", "CONCRETE_STAIRS"),
            Map.entry("CONCRETE_SLAB", "CONCRETE_SLAB"),
            Map.entry("CONCRETE_POWDER", "CONCRETE_POWDER"),
            Map.entry("HARNESS", "HARNESS"),
            Map.entry("BUNDLE", "DYED_BUNDLE"),
            Map.entry("CUSHION", "CUSHION"),
            Map.entry("DYE", "DYE"),
            Map.entry("BED", "BED"),
            Map.entry("BANNER", "BANNER"),
            Map.entry("CANDLE", "DYED_CANDLE")
    );

    private final Map<String, String> classRedirects = new HashMap<>();
    private final Map<MemberKey, MethodRedirect> methodRedirects = new HashMap<>();
    private final Map<MemberKey, MethodRedirect> constructorFactories = new HashMap<>();
    private final Map<MemberKey, FieldRedirect> fieldRedirects = new HashMap<>();
    private final Map<String, Map<String, String>> mixinMethodRenames = new HashMap<>();
    private final TinyMappingTable tinyTable;

    public BridgeMappingsRegistry() {
        this(TinyMappingTable.empty());
    }

    public BridgeMappingsRegistry(TinyMappingTable tinyTable) {
        this.tinyTable = tinyTable != null ? tinyTable : TinyMappingTable.empty();
        registerDefault263Rules();
    }

    /** Returns a copy mapping {@code ArmorMaterial} to the 1.16.5–1.20.4 interface adapter. */
    public BridgeMappingsRegistry withInterfaceArmorMaterial() {
        BridgeMappingsRegistry copy = new BridgeMappingsRegistry(this.tinyTable);
        copy.classRedirects.putAll(this.classRedirects);
        copy.registerClass("net/minecraft/world/item/ArmorMaterial", "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacyArmorMaterialInterface");
        copy.registerClass("net/minecraft/world/item/ArmorMaterials", "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacyInterfaceArmorMaterials");
        return copy;
    }

    /** Returns a copy with extra class redirects merged on top of existing redirects. */
    public BridgeMappingsRegistry withClassRedirects(Map<String, String> extraRedirects) {
        if (extraRedirects == null || extraRedirects.isEmpty()) {
            return this;
        }
        BridgeMappingsRegistry copy = new BridgeMappingsRegistry(this.tinyTable);
        copy.classRedirects.putAll(this.classRedirects);
        for (Map.Entry<String, String> entry : extraRedirects.entrySet()) {
            copy.registerClass(entry.getKey(), entry.getValue());
        }
        return copy;
    }

    public Map<String, String> classRedirects() {
        return Collections.unmodifiableMap(classRedirects);
    }

    public Map<MemberKey, MethodRedirect> methodRedirects() {
        return Collections.unmodifiableMap(methodRedirects);
    }

    public Map<MemberKey, FieldRedirect> fieldRedirects() {
        return Collections.unmodifiableMap(fieldRedirects);
    }

    public void registerClass(String from, String to) {
        if (from != null && to != null && !from.equals(to)) {
            classRedirects.put(from, to);
        }
    }

    public void registerMethod(
            String fromOwner,
            String fromName,
            String fromDesc,
            int targetOpcode,
            String toOwner,
            String toName,
            String toDesc,
            boolean isInterface
    ) {
        methodRedirects.put(
                new MemberKey(fromOwner, fromName, fromDesc),
                new MethodRedirect(targetOpcode, toOwner, toName, toDesc, isInterface)
        );
    }

    public void registerMixinMethodRename(String targetOwner, String fromName, String toName) {
        if (targetOwner != null && fromName != null && toName != null && !fromName.equals(toName)) {
            mixinMethodRenames.computeIfAbsent(targetOwner, _ -> new HashMap<>()).put(fromName, toName);
        }
    }

    /**
     * Remaps Mixin injector/accessor method references (bare name or {@code name(desc)})
     * against the enclosing {@code @Mixin} target class list.
     */
    public String resolveMixinMethodTarget(java.util.List<String> targetOwners, String targetSpec) {
        if (targetSpec == null || targetSpec.isEmpty() || targetOwners == null || targetOwners.isEmpty()) {
            return targetSpec;
        }
        int paren = targetSpec.indexOf('(');
        if (paren > 0 && !targetSpec.startsWith("L") && !targetSpec.contains(";") && !targetSpec.contains("/")) {
            String rawName = targetSpec.substring(0, paren);
            String rawDesc = targetSpec.substring(paren);
            String mappedDesc = MixinAndWidenerRewriter.remapDescriptor(rawDesc, this);
            for (String owner : targetOwners) {
                String resolvedName = resolveMethodName(owner, rawName, rawDesc);
                if (!rawName.equals(resolvedName)) {
                    return resolvedName + mappedDesc;
                }
            }
            return rawName + mappedDesc;
        }
        if (paren < 0 && !targetSpec.contains("/") && !targetSpec.contains(".") && !targetSpec.contains(";")) {
            for (String owner : targetOwners) {
                Map<String, String> ownerRenames = mixinMethodRenames.get(owner);
                if (ownerRenames == null) {
                    ownerRenames = mixinMethodRenames.get(resolveClass(owner));
                }
                if (ownerRenames != null) {
                    String mapped = ownerRenames.get(targetSpec);
                    if (mapped != null) {
                        return mapped;
                    }
                }
            }
        }
        return targetSpec;
    }

    public void registerField(
            String fromOwner,
            String fromName,
            String fromDesc,
            String toOwner,
            String toName,
            String toDesc
    ) {
        fieldRedirects.put(
                new MemberKey(fromOwner, fromName, fromDesc),
                new FieldRedirect(toOwner, toName, toDesc)
        );
    }

    /** Resolves class rename chains across Tiny mappings + 26.3 moves with cycle protection. */
    public String resolveClass(String internalName) {
        if (internalName == null) {
            return null;
        }
        String current = tinyTable.classes().getOrDefault(internalName, internalName);
        Set<String> seen = null;
        while (classRedirects.containsKey(current)) {
            if (seen == null) {
                seen = new HashSet<>(4);
            }
            if (!seen.add(current)) {
                break;
            }
            current = classRedirects.get(current);
        }
        return current;
    }

    /** Resolves Tiny-only field renames so ClassRemapper does not clobber explicit FieldRedirect keys. */
    public String resolveTinyField(String owner, String name, String desc) {
        String tinyMapped = tinyTable.resolveFieldName(owner, name, desc);
        return tinyMapped != null ? tinyMapped : name;
    }

    /** Resolves Tiny-only method renames so ClassRemapper does not clobber explicit MethodRedirect keys. */
    public String resolveTinyMethodName(String owner, String name, String desc) {
        String tinyMapped = tinyTable.resolveMethodName(owner, name, desc);
        return tinyMapped != null ? tinyMapped : name;
    }

    public String resolveField(String owner, String name, String desc) {
        FieldRedirect direct = fieldRedirects.get(new MemberKey(owner, name, desc));
        if (direct != null) {
            return direct.name();
        }
        String resolvedOwner = resolveClass(owner);
        FieldRedirect post = fieldRedirects.get(new MemberKey(resolvedOwner, name, desc));
        if (post != null) {
            return post.name();
        }
        String tinyMapped = tinyTable.resolveFieldName(owner, name, desc);
        return tinyMapped != null ? tinyMapped : name;
    }

    public static boolean isPlatformOrShimClass(String internalName) {
        if (internalName == null) {
            return false;
        }
        return internalName.startsWith("net/minecraft/")
                || internalName.startsWith("com/mojang/")
                || internalName.startsWith("io/github/mcbridge/shim/")
                || internalName.startsWith("net/neoforged/")
                || internalName.startsWith("net/minecraftforge/")
                || internalName.startsWith("net/fabricmc/");
    }

    public FieldRedirect resolveFieldRedirect(String owner, String name, String desc) {
        FieldRedirect direct = fieldRedirects.get(new MemberKey(owner, name, desc));
        if (direct != null) {
            return direct;
        }
        String resolvedOwner = resolveClass(owner);
        FieldRedirect post = fieldRedirects.get(new MemberKey(resolvedOwner, name, desc));
        if (post != null) {
            return post;
        }
        if ("net/minecraft/world/entity/EntityType".equals(resolvedOwner)
                && "Lnet/minecraft/world/entity/EntityType;".equals(desc)) {
            return new FieldRedirect("net/minecraft/world/entity/EntityTypes", name, desc);
        }
        if ("net/minecraft/world/level/block/entity/BlockEntityType".equals(resolvedOwner)
                && "Lnet/minecraft/world/level/block/entity/BlockEntityType;".equals(desc)) {
            return new FieldRedirect("net/minecraft/world/level/block/entity/BlockEntityTypes", name, desc);
        }
        if ("net/minecraft/world/entity/SpawnPlacementType".equals(resolvedOwner)
                && "Lnet/minecraft/world/entity/SpawnPlacementType;".equals(desc)) {
            return new FieldRedirect("net/minecraft/world/entity/SpawnPlacementTypes", name, desc);
        }
        return null;
    }

    public FieldRedirect resolveFieldRedirect(String owner, String name, String desc, ClassHierarchyIndex hierarchy) {
        FieldRedirect direct = resolveFieldRedirect(owner, name, desc);
        if (direct != null || hierarchy == null || owner == null || name == null || desc == null) {
            return direct;
        }
        Set<String> visited = new HashSet<>(8);
        String cur = resolveClass(owner);
        while (cur != null && !"java/lang/Object".equals(cur) && visited.add(cur)) {
            if (!isPlatformOrShimClass(cur) && hierarchy.declaresField(cur, name, desc)) {
                return null;
            }
            if (!cur.equals(owner)) {
                FieldRedirect found = resolveFieldRedirect(cur, name, desc);
                if (found != null) {
                    return found;
                }
            }
            cur = hierarchy.superOf(cur);
        }
        return null;
    }

    /**
     * Resolves legacy static color fields on {@code Blocks} and {@code Items}
     * (collapsed into {@code ColorCollection<Block>} / {@code ColorCollection<Item>} in MC 26.3).
     */
    public DyedFieldAccess resolveDyedCollectionField(String owner, String name, String desc) {
        if (owner == null || name == null || desc == null) {
            return null;
        }
        String resolvedOwner = resolveClass(owner);
        String resolvedName = resolveTinyField(owner, name, desc);
        final Map<String, String> suffixMap;
        final String targetType;
        if ("net/minecraft/world/level/block/Blocks".equals(resolvedOwner)
                && ("Lnet/minecraft/world/level/block/Block;".equals(desc)
                || "Lnet/minecraft/class_2248;".equals(desc))) {
            suffixMap = BLOCK_DYED_COLLECTIONS;
            targetType = "net/minecraft/world/level/block/Block";
        } else if ("net/minecraft/world/item/Items".equals(resolvedOwner)
                && ("Lnet/minecraft/world/item/Item;".equals(desc)
                || "Lnet/minecraft/class_1792;".equals(desc))) {
            suffixMap = ITEM_DYED_COLLECTIONS;
            targetType = "net/minecraft/world/item/Item";
        } else {
            return null;
        }
        for (Map.Entry<String, String> prefix : DYE_PREFIX_TO_ACCESSOR.entrySet()) {
            if (resolvedName.startsWith(prefix.getKey())) {
                String suffix = resolvedName.substring(prefix.getKey().length());
                String collectionField = suffixMap.get(suffix);
                if (collectionField != null) {
                    return new DyedFieldAccess(resolvedOwner, collectionField, prefix.getValue(), targetType);
                }
            }
        }
        return null;
    }

    public void registerConstructorFactory(
            String owner,
            String ctorDesc,
            String toOwner,
            String toName,
            String toDesc
    ) {
        constructorFactories.put(
                new MemberKey(owner, "<init>", ctorDesc),
                new MethodRedirect(Opcodes.INVOKESTATIC, toOwner, toName, toDesc, false)
        );
    }

    public MethodRedirect resolveConstructorFactory(String owner, String ctorDesc) {
        if (owner == null || ctorDesc == null) {
            return null;
        }
        MethodRedirect direct = constructorFactories.get(new MemberKey(owner, "<init>", ctorDesc));
        if (direct != null) {
            return direct;
        }
        String resolvedOwner = resolveClass(owner);
        if (!resolvedOwner.equals(owner)) {
            return constructorFactories.get(new MemberKey(resolvedOwner, "<init>", ctorDesc));
        }
        return null;
    }

    public String resolveMethodName(String owner, String name, String desc) {
        MethodRedirect direct = resolveMethodRedirect(owner, name, desc);
        if (direct != null && (direct.opcode() == Opcodes.INVOKEVIRTUAL || direct.opcode() == Opcodes.INVOKEINTERFACE || direct.opcode() == Opcodes.INVOKESTATIC || direct.opcode() == Opcodes.INVOKESPECIAL)) {
            return direct.name();
        }
        String tinyMapped = tinyTable.resolveMethodName(owner, name, desc);
        return tinyMapped != null ? tinyMapped : name;
    }

    public MethodRedirect resolveMethodRedirect(String owner, String name, String desc) {
        MethodRedirect direct = methodRedirects.get(new MemberKey(owner, name, desc));
        if (direct != null) {
            return direct;
        }
        String resolvedOwner = resolveClass(owner);
        if (!resolvedOwner.equals(owner)) {
            MethodRedirect byOwner = methodRedirects.get(new MemberKey(resolvedOwner, name, desc));
            if (byOwner != null) {
                return byOwner;
            }
        }
        if (desc != null) {
            String remappedDesc = MixinAndWidenerRewriter.remapDescriptor(desc, this);
            if (!remappedDesc.equals(desc)) {
                MethodRedirect byDesc = methodRedirects.get(new MemberKey(resolvedOwner, name, remappedDesc));
                if (byDesc != null) {
                    return byDesc;
                }
            }
        }
        return null;
    }

    public MethodRedirect resolveMethodRedirect(
            String owner,
            String name,
            String desc,
            int opcode,
            ClassHierarchyIndex hierarchy
    ) {
        MethodRedirect direct = resolveMethodRedirect(owner, name, desc);
        if (direct != null) {
            if (opcode == Opcodes.INVOKESPECIAL
                    && (("prepareMobModel".equals(name)
                    && ("(Lnet/minecraft/world/entity/Entity;FFF)V".equals(desc)
                    || "(Lnet/minecraft/world/entity/LivingEntity;FFF)V".equals(desc)))
                    || "placeTrunk".equals(name)
                    || "createFoliage".equals(name)
                    || "foliageHeight".equals(name)
                    || "placeRoots".equals(name))) {
                return null;
            }
            if (opcode == Opcodes.INVOKESPECIAL
                    && direct.opcode() != Opcodes.INVOKESTATIC
                    && direct.name().equals(name)
                    && direct.desc().equals(desc)) {
                return null;
            }
            return direct;
        }
        if (hierarchy == null || owner == null || name == null || desc == null
                || "<init>".equals(name) || "<clinit>".equals(name)) {
            return null;
        }
        Set<String> visited = new HashSet<>(12);
        String cur = resolveClass(owner);
        while (cur != null && !"java/lang/Object".equals(cur) && visited.add(cur)) {
            if (!cur.equals(owner)) {
                MethodRedirect found = resolveMethodRedirect(cur, name, desc);
                if (found != null) {
                    if (opcode == Opcodes.INVOKESPECIAL
                            && (("prepareMobModel".equals(name)
                            && ("(Lnet/minecraft/world/entity/Entity;FFF)V".equals(desc)
                            || "(Lnet/minecraft/world/entity/LivingEntity;FFF)V".equals(desc)))
                            || "placeTrunk".equals(name)
                            || "createFoliage".equals(name)
                            || "foliageHeight".equals(name)
                            || "placeRoots".equals(name))) {
                        return null;
                    }
                    if (opcode == Opcodes.INVOKESPECIAL
                            && found.opcode() != Opcodes.INVOKESTATIC
                            && found.name().equals(name)
                            && found.desc().equals(desc)) {
                        return null;
                    }
                    return found;
                }
            }
            if ((!isPlatformOrShimClass(cur) || cur.startsWith("io/github/mcbridge/shim/"))
                    && opcode != Opcodes.INVOKESTATIC
                    && hierarchy.declaresMethod(cur, name, desc)) {
                return null;
            }
            if (opcode != Opcodes.INVOKESPECIAL) {
                for (String iface : hierarchy.interfacesOf(cur)) {
                    if (iface != null && visited.add(iface)) {
                        MethodRedirect ifaceFound = resolveMethodRedirect(iface, name, desc);
                        if (ifaceFound != null) {
                            return ifaceFound;
                        }
                    }
                }
            }
            cur = hierarchy.superOf(cur);
        }
        return null;
    }

    private void registerDefault263Rules() {
        registerRenderPearlMoves();
        registerAuthlib10Moves();
        registerSurfaceRulesToMaterialRules();
        registerVanilla1165To263ClassMoves();
        registerVanilla263ClassMoves();
        registerVanilla263ExtendedMoves();
        registerRemovedToolShims();
        registerRemovedMcShims();
        registerFabricApi263Bridges();
        registerForgeAndNeoForgeBridges();
        registerForgeAndNeoForgeExtendedShims();
        registerExternalLibraryBridges();
        registerWerewolvesVampirismBridges();
        registerMethodAndFieldRedirects();
    }

    private void registerRenderPearlMoves() {
        registerClass("com/mojang/blaze3d/GpuDeviceLossException", "com/mojang/renderpearl/api/device/GpuDeviceLossException");
        registerClass("com/mojang/blaze3d/GpuFormat", "com/mojang/renderpearl/api/GpuFormat");
        registerClass("com/mojang/blaze3d/GpuFormat$ComponentType", "com/mojang/renderpearl/api/GpuFormat$ComponentType");
        registerClass("com/mojang/blaze3d/textures/TextureFormat", "com/mojang/renderpearl/api/GpuFormat");
        registerClass("com/mojang/blaze3d/GpuOutOfMemoryException", "com/mojang/renderpearl/api/device/GpuOutOfMemoryException");
        registerClass("com/mojang/blaze3d/IndexType", "com/mojang/renderpearl/api/pipeline/IndexType");
        registerClass("com/mojang/blaze3d/vertex/VertexFormat$IndexType", "com/mojang/renderpearl/api/pipeline/IndexType");
        registerClass("com/mojang/blaze3d/PrimitiveTopology", "com/mojang/renderpearl/api/pipeline/PrimitiveTopology");
        registerClass("com/mojang/blaze3d/vertex/VertexFormat$Mode", "com/mojang/renderpearl/api/pipeline/PrimitiveTopology");

        registerClass("com/mojang/blaze3d/buffers/GpuBuffer", "com/mojang/renderpearl/api/buffers/GpuBuffer");
        registerClass("com/mojang/blaze3d/buffers/GpuBuffer$Usage", "com/mojang/renderpearl/api/buffers/GpuBuffer$Usage");
        registerClass("com/mojang/blaze3d/buffers/GpuBufferSlice", "com/mojang/renderpearl/api/buffers/GpuBufferSlice");
        registerClass("com/mojang/blaze3d/buffers/GpuBufferSlice$MappedView", "com/mojang/renderpearl/api/buffers/GpuBufferSlice$MappedView");
        registerClass("com/mojang/blaze3d/buffers/GpuFence", "com/mojang/renderpearl/api/commands/GpuFence");

        registerClass("com/mojang/blaze3d/pipeline/BindGroupLayout", "com/mojang/renderpearl/api/pipeline/BindGroupLayout");
        registerClass("com/mojang/blaze3d/pipeline/BindGroupLayout$Builder", "com/mojang/renderpearl/api/pipeline/BindGroupLayout$Builder");
        registerClass("com/mojang/blaze3d/pipeline/BindGroupLayout$UniformDescription", "com/mojang/renderpearl/api/pipeline/BindGroupLayout$UniformDescription");
        registerClass("com/mojang/blaze3d/pipeline/BlendEquation", "com/mojang/renderpearl/api/pipeline/BlendEquation");
        registerClass("com/mojang/blaze3d/pipeline/BlendFunction", "com/mojang/renderpearl/api/pipeline/BlendFunction");
        registerClass("com/mojang/blaze3d/pipeline/ColorTargetState", "com/mojang/renderpearl/api/pipeline/ColorTargetState");
        registerClass("com/mojang/blaze3d/pipeline/ColorTargetState$WriteMask", "com/mojang/renderpearl/api/pipeline/ColorTargetState$WriteMask");
        registerClass("com/mojang/blaze3d/pipeline/CompiledRenderPipeline", "com/mojang/renderpearl/api/pipeline/CompiledRenderPipeline");
        registerClass("com/mojang/blaze3d/pipeline/DepthStencilState", "com/mojang/renderpearl/api/pipeline/DepthStencilState");
        registerClass("com/mojang/blaze3d/pipeline/RenderPipeline", "com/mojang/renderpearl/api/pipeline/RenderPipeline");
        registerClass("com/mojang/blaze3d/pipeline/RenderPipeline$Builder", "com/mojang/renderpearl/api/pipeline/RenderPipeline$Builder");
        registerClass("com/mojang/blaze3d/pipeline/RenderPipeline$Snippet", "com/mojang/renderpearl/api/pipeline/RenderPipeline$Snippet");

        registerClass("com/mojang/blaze3d/platform/BlendFactor", "com/mojang/renderpearl/api/pipeline/BlendFactor");
        registerClass("com/mojang/blaze3d/platform/BlendOp", "com/mojang/renderpearl/api/pipeline/BlendOp");
        registerClass("com/mojang/blaze3d/platform/CompareOp", "com/mojang/renderpearl/api/pipeline/CompareOp");
        registerClass("com/mojang/blaze3d/platform/PolygonMode", "com/mojang/renderpearl/api/pipeline/PolygonMode");

        registerClass("com/mojang/blaze3d/shaders/GpuDebugOptions", "com/mojang/renderpearl/api/device/GpuDebugOptions");
        registerClass("com/mojang/blaze3d/shaders/ShaderSource", "com/mojang/renderpearl/api/pipeline/ShaderSource");
        registerClass("com/mojang/blaze3d/shaders/ShaderType", "com/mojang/renderpearl/api/pipeline/ShaderType");
        registerClass("com/mojang/blaze3d/shaders/UniformType", "com/mojang/renderpearl/api/pipeline/UniformType");

        registerClass("com/mojang/blaze3d/systems/BackendCreationException", "com/mojang/renderpearl/api/device/BackendCreationException");
        registerClass("com/mojang/blaze3d/systems/BackendCreationException$Reason", "com/mojang/renderpearl/api/device/BackendCreationException$Reason");
        registerClass("com/mojang/blaze3d/systems/CommandEncoder", "com/mojang/renderpearl/api/commands/CommandEncoder");
        registerClass("com/mojang/blaze3d/systems/DeviceFeatures", "com/mojang/renderpearl/api/device/DeviceFeatures");
        registerClass("com/mojang/blaze3d/systems/DeviceInfo", "com/mojang/renderpearl/api/device/DeviceInfo");
        registerClass("com/mojang/blaze3d/systems/DeviceLimits", "com/mojang/renderpearl/api/device/DeviceLimits");
        registerClass("com/mojang/blaze3d/systems/DeviceType", "com/mojang/renderpearl/api/device/DeviceType");
        registerClass("com/mojang/blaze3d/systems/GpuBackend", "com/mojang/renderpearl/api/device/GpuBackend");
        registerClass("com/mojang/blaze3d/systems/GpuDevice", "com/mojang/renderpearl/api/device/GpuDevice");
        registerClass("com/mojang/blaze3d/systems/GpuQuery", "com/mojang/renderpearl/api/commands/GpuQuery");
        registerClass("com/mojang/blaze3d/systems/GpuQueryPool", "com/mojang/renderpearl/api/commands/GpuQueryPool");
        registerClass("com/mojang/blaze3d/systems/GpuSurface", "com/mojang/renderpearl/api/device/GpuSurface");
        registerClass("com/mojang/blaze3d/systems/GpuSurface$Configuration", "com/mojang/renderpearl/api/device/GpuSurface$Configuration");
        registerClass("com/mojang/blaze3d/systems/GpuSurface$PresentMode", "com/mojang/renderpearl/api/device/GpuSurface$PresentMode");
        registerClass("com/mojang/blaze3d/systems/HintsAndWorkarounds", "com/mojang/renderpearl/api/device/HintsAndWorkarounds");
        registerClass("com/mojang/blaze3d/systems/RenderPass", "com/mojang/renderpearl/api/commands/RenderPass");
        registerClass("com/mojang/blaze3d/systems/RenderPass$Draw", "com/mojang/renderpearl/api/commands/RenderPass$Draw");
        registerClass("com/mojang/blaze3d/systems/RenderPass$RenderArea", "com/mojang/renderpearl/api/commands/RenderPass$RenderArea");
        registerClass("com/mojang/blaze3d/systems/RenderPass$UniformUploader", "com/mojang/renderpearl/api/commands/RenderPass$UniformUploader");
        registerClass("com/mojang/blaze3d/systems/RenderPassDescriptor", "com/mojang/renderpearl/api/commands/RenderPassDescriptor");
        registerClass("com/mojang/blaze3d/systems/RenderPassDescriptor$Attachment", "com/mojang/renderpearl/api/commands/RenderPassDescriptor$Attachment");
        registerClass("com/mojang/blaze3d/systems/SurfaceException", "com/mojang/renderpearl/api/device/SurfaceException");
        registerClass("com/mojang/blaze3d/systems/TransientMemory", "com/mojang/renderpearl/api/buffers/TransientMemory");

        registerClass("com/mojang/blaze3d/textures/AddressMode", "com/mojang/renderpearl/api/textures/AddressMode");
        registerClass("com/mojang/blaze3d/textures/FilterMode", "com/mojang/renderpearl/api/textures/FilterMode");
        registerClass("com/mojang/blaze3d/textures/GpuSampler", "com/mojang/renderpearl/api/textures/GpuSampler");
        registerClass("com/mojang/blaze3d/textures/GpuTexture", "com/mojang/renderpearl/api/textures/GpuTexture");
        registerClass("com/mojang/blaze3d/textures/GpuTexture$Usage", "com/mojang/renderpearl/api/textures/GpuTexture$Usage");
        registerClass("com/mojang/blaze3d/textures/GpuTextureView", "com/mojang/renderpearl/api/textures/GpuTextureView");

        registerClass("com/mojang/blaze3d/vertex/VertexFormat", "com/mojang/renderpearl/api/vertex/VertexFormat");
        registerClass("com/mojang/blaze3d/vertex/VertexFormat$Builder", "com/mojang/renderpearl/api/vertex/VertexFormat$Builder");
        registerClass("com/mojang/blaze3d/vertex/VertexFormatElement", "com/mojang/renderpearl/api/vertex/VertexFormatElement");
        registerClass("com/mojang/blaze3d/opengl/GlStateManager", "com/mojang/renderpearl/backend/opengl/GlStateManager");
    }

    private void registerAuthlib10Moves() {
        String authlib = "com/mojang/authlib/";
        registerClass(authlib + "minecraft/MinecraftSessionService", authlib + "minecraft/SessionService");
        registerClass(authlib + "yggdrasil/ProfileResult", authlib + "services/ProfileResult");
        registerClass(authlib + "yggdrasil/ProfileActionType", authlib + "services/ProfileActionType");
        registerClass(authlib + "yggdrasil/ProfileNotFoundException", authlib + "services/ProfileNotFoundException");
    }

    private void registerSurfaceRulesToMaterialRules() {
        String surface = "net/minecraft/world/level/levelgen/SurfaceRules";
        String material = "net/minecraft/world/level/levelgen/material/";
        registerClass(surface, material + "MaterialRules");
        registerClass(surface + "$RuleSource", material + "rule/MaterialRule");
        registerClass(surface + "$ConditionSource", material + "condition/MaterialCondition");
        registerClass(surface + "$SequenceRuleSource", material + "rule/SequenceRule");
        registerClass(surface + "$TestRuleSource", material + "rule/ConditionRule");
        registerClass(surface + "$BlockRuleSource", material + "rule/BlockRule");
        registerClass(surface + "$Bandlands", material + "rule/BandlandsRule");
        registerClass(surface + "$NotConditionSource", material + "condition/NotCondition");
        registerClass(surface + "$BiomeConditionSource", material + "condition/BiomeCondition");
        registerClass(surface + "$Hole", material + "condition/HoleCondition");
        registerClass(surface + "$Steep", material + "condition/SteepCondition");
        registerClass(surface + "$Temperature", material + "condition/TemperatureCondition");
        registerClass(surface + "$AbovePreliminarySurface", material + "condition/AbovePreliminarySurfaceCondition");
        registerClass(surface + "$NoiseThresholdConditionSource", material + "condition/NoiseThresholdCondition");
        registerClass(surface + "$StoneDepthCheck", material + "condition/StoneDepthCondition");
        registerClass(surface + "$VerticalGradientConditionSource", material + "condition/VerticalGradientCondition");
        registerClass(surface + "$WaterConditionSource", material + "condition/WaterCondition");
        registerClass(surface + "$YConditionSource", material + "condition/YCondition");
    }

    private void registerVanilla263ClassMoves() {
        registerClass("net/minecraft/world/entity/monster/EnderMan", "net/minecraft/world/entity/monster/Enderman");
        registerClass("net/minecraft/world/entity/monster/EnderMan$EndermanFreezeWhenLookedAt", "net/minecraft/world/entity/monster/Enderman$EndermanFreezeWhenLookedAt");
        registerClass("net/minecraft/world/entity/monster/EnderMan$EndermanLookForPlayerGoal", "net/minecraft/world/entity/monster/Enderman$EndermanLookForPlayerGoal");
        registerClass("net/minecraft/world/entity/monster/EnderMan$EndermanTakeBlockGoal", "net/minecraft/world/entity/monster/Enderman$EndermanTakeBlockGoal");
        registerClass("net/minecraft/world/entity/monster/EnderMan$EndermanLeaveBlockGoal", "net/minecraft/world/entity/monster/Enderman$EndermanLeaveBlockGoal");
        registerClass("net/minecraft/world/level/block/RedStoneWireBlock", "net/minecraft/world/level/block/RedstoneWireBlock");
        registerClass("net/minecraft/world/level/block/RedStoneWireBlock$1", "net/minecraft/world/level/block/RedstoneWireBlock$1");
        registerClass("net/minecraft/world/level/entity/EntityAccess", "net/minecraft/world/level/entity/EntityAccess");
        registerClass("net/minecraft/core/RegistryCodecs", "net/minecraft/core/registries/codec/RegistryCodecs");
        registerClass("net/minecraft/resources/HolderSetCodec", "net/minecraft/core/registries/codec/HolderSetCodec");
        registerClass("net/minecraft/resources/RegistryFileCodec", "net/minecraft/core/registries/codec/RegistryFileCodec");
        registerClass("net/minecraft/resources/RegistryFixedCodec", "net/minecraft/core/registries/codec/RegistryFixedCodec");
        registerClass("net/minecraft/server/commands/ItemCommands", "net/minecraft/server/commands/item/ItemCommands");
        registerClass("net/minecraft/world/level/storage/loot/predicates/LootItemConditions", "net/minecraft/world/level/storage/loot/predicates/LootItemConditionTypes");
        registerClass("net/minecraft/world/level/levelgen/DensityFunction", "net/minecraft/world/level/levelgen/densityfunction/DensityFunction");
        registerClass("net/minecraft/world/level/levelgen/DensityFunctions", "net/minecraft/world/level/levelgen/densityfunction/DensityFunctions");
        registerClass("net/minecraft/world/level/levelgen/DensityFunctions$HolderHolder", "net/minecraft/world/level/levelgen/densityfunction/DensityFunctions$HolderHolder");
        registerClass("net/minecraft/world/level/storage/loot/providers/number/BinomialDistributionGenerator", "net/minecraft/world/level/storage/loot/providers/number/ints/BinomialDistributionGenerator");
        registerClass("net/minecraft/world/level/storage/loot/providers/number/ScoreboardValue", "net/minecraft/world/level/storage/loot/providers/number/ints/ScoreboardValue");
        registerClass("net/minecraft/world/level/storage/loot/providers/number/EnchantmentLevelProvider", "net/minecraft/world/level/storage/loot/providers/number/floats/EnchantmentLevelProvider");
    }

    private void registerRemovedToolShims() {
        registerClass("net/minecraft/world/item/AxeItem", "io/github/mcbridge/shim/mc/LegacyAxeItem");
        registerClass("net/minecraft/world/item/ShovelItem", "io/github/mcbridge/shim/mc/LegacyShovelItem");
        registerClass("net/minecraft/world/item/HoeItem", "io/github/mcbridge/shim/mc/LegacyHoeItem");
    }

    private void registerFabricApi263Bridges() {
        String oldWre = "net/fabricmc/fabric/api/client/rendering/v1/WorldRenderEvents";
        String bridgeWre = "io/github/mcbridge/shim/fabric/WorldRenderEventsBridge";
        registerClass(oldWre, bridgeWre);
        for (String nested : new String[]{
                "Start", "AfterSetup", "BeforeEntities", "AfterEntities",
                "AfterTranslucent", "DebugRender", "Last", "End",
                "BeforeBlockOutline", "AfterBlockOutline"
        }) {
            registerClass(oldWre + "$" + nested, bridgeWre + "$" + nested);
        }
        registerClass(
                "net/fabricmc/fabric/api/client/rendering/v1/WorldRenderContext",
                "io/github/mcbridge/shim/fabric/WorldRenderContextBridge"
        );
        registerClass(
                "net/fabricmc/fabric/api/client/rendering/v1/level/LevelRenderEvents$EndExtraction",
                "net/fabricmc/fabric/api/client/rendering/v1/level/LevelExtractionEvents$EndExtraction"
        );
        registerClass(
                "net/fabricmc/fabric/api/client/rendering/v1/level/LevelRenderEvents$AfterBlockOutlineExtraction",
                "net/fabricmc/fabric/api/client/rendering/v1/level/LevelExtractionEvents$AfterBlockOutlineExtraction"
        );
        registerClass(
                "net/fabricmc/fabric/api/registry/FuelRegistry",
                "io/github/mcbridge/shim/fabric/LegacyFuelRegistryBridge"
        );
        registerClass(
                "net/fabricmc/fabric/api/registry/FuelRegistry$Builder",
                "io/github/mcbridge/shim/fabric/LegacyFuelRegistryBridge$Builder"
        );
        String fabPkg = "io/github/mcbridge/shim/fabric/LegacyFabricApiBridge";
        registerClass("net/fabricmc/fabric/api/itemgroup/v1/FabricItemGroup", "net/fabricmc/fabric/api/creativetab/v1/FabricCreativeModeTab");
        registerClass("net/fabricmc/fabric/api/tag/convention/v1/ConventionalItemTags", "net/fabricmc/fabric/api/tag/convention/v2/ConventionalItemTags");
        registerClass("net/fabricmc/fabric/api/gamerule/v1/GameRuleFactory", fabPkg + "$GameRuleFactory");
        registerClass("net/fabricmc/fabric/api/gamerule/v1/GameRuleRegistry", fabPkg + "$GameRuleRegistry");
        registerClass("net/fabricmc/fabric/api/item/v1/FabricItemSettings", fabPkg + "$FabricItemSettings");
        registerClass("net/fabricmc/fabric/api/object/builder/v1/entity/FabricEntityTypeBuilder", fabPkg + "$FabricEntityTypeBuilder");
        registerClass("net/fabricmc/fabric/api/object/builder/v1/entity/FabricEntityTypeBuilder$Living", fabPkg + "$FabricEntityTypeBuilder$Living");
        registerClass("net/fabricmc/fabric/api/object/builder/v1/entity/FabricEntityTypeBuilder$Mob", fabPkg + "$FabricEntityTypeBuilder$Mob");
        registerClass("net/fabricmc/fabric/api/client/rendering/v1/ColorProviderRegistry", fabPkg + "$ColorProviderRegistry");
        registerClass("net/fabricmc/fabric/api/client/rendering/v1/EntityModelLayerRegistry", fabPkg + "$EntityModelLayerRegistry");
        registerClass("net/fabricmc/fabric/api/client/rendering/v1/EntityModelLayerRegistry$TexturedModelDataProvider", fabPkg + "$EntityModelLayerRegistry$TexturedModelDataProvider");
        registerClass("net/fabricmc/fabric/api/client/particle/v1/ParticleFactoryRegistry", fabPkg + "$ParticleFactoryRegistry");
        registerClass("net/fabricmc/fabric/api/client/particle/v1/ParticleFactoryRegistry$PendingParticleFactory", fabPkg + "$ParticleFactoryRegistry$PendingParticleFactory");
        registerClass("net/fabricmc/fabric/api/client/particle/v1/FabricSpriteProvider", fabPkg + "$FabricSpriteProvider");
        registerClass("net/fabricmc/fabric/api/client/rendering/v1/LivingEntityFeatureRendererRegistrationCallback", fabPkg + "$LivingEntityFeatureRendererRegistrationCallback");
        registerClass("net/fabricmc/fabric/api/client/rendering/v1/LivingEntityFeatureRendererRegistrationCallback$RegistrationHelper", fabPkg + "$LivingEntityFeatureRendererRegistrationCallback$RegistrationHelper");
        registerClass("net/fabricmc/fabric/api/client/rendering/v1/BuiltinItemRendererRegistry", fabPkg + "$BuiltinItemRendererRegistry");
        registerClass("net/fabricmc/fabric/api/client/rendering/v1/BuiltinItemRendererRegistry$DynamicItemRenderer", fabPkg + "$BuiltinItemRendererRegistry$DynamicItemRenderer");
        registerClass("net/fabricmc/fabric/api/client/rendering/v1/DimensionRenderingRegistry", fabPkg + "$DimensionRenderingRegistry");
        registerClass("net/fabricmc/fabric/api/client/rendering/v1/CoreShaderRegistrationCallback", fabPkg + "$CoreShaderRegistrationCallback");
        registerClass("net/fabricmc/fabric/api/client/rendering/v1/CoreShaderRegistrationCallback$RegistrationContext", fabPkg + "$CoreShaderRegistrationCallback$RegistrationContext");
        registerClass("net/fabricmc/fabric/api/dimension/v1/FabricDimensions", fabPkg + "$FabricDimensions");
        registerClass("net/fabricmc/fabric/api/networking/v1/PacketByteBufs", "net/fabricmc/fabric/api/networking/v1/FriendlyByteBufs");
        registerClass(
                "net/fabricmc/fabric/api/networking/v1/ServerPlayNetworking$PlayChannelHandler",
                fabPkg + "$LegacyServerPlayChannelHandler"
        );
        registerClass(
                "net/fabricmc/fabric/api/client/networking/v1/ClientPlayNetworking$PlayChannelHandler",
                fabPkg + "$LegacyClientPlayChannelHandler"
        );
        String srvNet = "net/fabricmc/fabric/api/networking/v1/ServerPlayNetworking";
        String cliNet = "net/fabricmc/fabric/api/client/networking/v1/ClientPlayNetworking";
        String idDesc = "Lnet/minecraft/resources/Identifier;";
        String bufDesc = "Lnet/minecraft/network/FriendlyByteBuf;";
        String pktDesc = "Lnet/minecraft/network/protocol/Packet;";
        registerMethod(
                srvNet, "registerGlobalReceiver",
                "(" + idDesc + "Lnet/fabricmc/fabric/api/networking/v1/ServerPlayNetworking$PlayChannelHandler;)Z",
                Opcodes.INVOKESTATIC, fabPkg, "registerServerPlayReceiver",
                "(" + idDesc + "L" + fabPkg + "$LegacyServerPlayChannelHandler;)Z", false
        );
        registerMethod(
                srvNet, "registerGlobalReceiver",
                "(" + idDesc + "L" + fabPkg + "$LegacyServerPlayChannelHandler;)Z",
                Opcodes.INVOKESTATIC, fabPkg, "registerServerPlayReceiver",
                "(" + idDesc + "L" + fabPkg + "$LegacyServerPlayChannelHandler;)Z", false
        );
        registerMethod(
                srvNet, "createS2CPacket",
                "(" + idDesc + bufDesc + ")" + pktDesc,
                Opcodes.INVOKESTATIC, fabPkg, "createS2CPacket",
                "(" + idDesc + bufDesc + ")" + pktDesc, false
        );
        registerMethod(
                srvNet, "send",
                "(Lnet/minecraft/server/level/ServerPlayer;" + idDesc + bufDesc + ")V",
                Opcodes.INVOKESTATIC, fabPkg, "sendServerPlay",
                "(Lnet/minecraft/server/level/ServerPlayer;" + idDesc + bufDesc + ")V", false
        );
        registerMethod(
                cliNet, "registerGlobalReceiver",
                "(" + idDesc + "Lnet/fabricmc/fabric/api/client/networking/v1/ClientPlayNetworking$PlayChannelHandler;)Z",
                Opcodes.INVOKESTATIC, fabPkg, "registerClientPlayReceiver",
                "(" + idDesc + "L" + fabPkg + "$LegacyClientPlayChannelHandler;)Z", false
        );
        registerMethod(
                cliNet, "registerGlobalReceiver",
                "(" + idDesc + "L" + fabPkg + "$LegacyClientPlayChannelHandler;)Z",
                Opcodes.INVOKESTATIC, fabPkg, "registerClientPlayReceiver",
                "(" + idDesc + "L" + fabPkg + "$LegacyClientPlayChannelHandler;)Z", false
        );
        registerMethod(
                cliNet, "createC2SPacket",
                "(" + idDesc + bufDesc + ")" + pktDesc,
                Opcodes.INVOKESTATIC, fabPkg, "createC2SPacket",
                "(" + idDesc + bufDesc + ")" + pktDesc, false
        );
        registerMethod(
                cliNet, "send",
                "(" + idDesc + bufDesc + ")V",
                Opcodes.INVOKESTATIC, fabPkg, "sendClientPlay",
                "(" + idDesc + bufDesc + ")V", false
        );
        registerMethod(
                "net/fabricmc/fabric/api/networking/v1/PacketSender", "sendPacket",
                "(" + idDesc + bufDesc + ")V",
                Opcodes.INVOKESTATIC, fabPkg, "sendLegacyPacket",
                "(Lnet/fabricmc/fabric/api/networking/v1/PacketSender;" + idDesc + bufDesc + ")V", false
        );
        registerClass("net/fabricmc/fabric/api/entity/event/v1/ServerEntityWorldChangeEvents", fabPkg + "$ServerEntityWorldChangeEvents");
        registerClass("net/fabricmc/fabric/api/entity/event/v1/ServerEntityWorldChangeEvents$AfterPlayerChange", fabPkg + "$ServerEntityWorldChangeEvents$AfterPlayerChange");
        registerClass("net/fabricmc/fabric/api/registry/LandPathNodeTypesRegistry", fabPkg + "$LandPathNodeTypesRegistry");
        registerClass("net/fabricmc/fabric/api/registry/LandPathNodeTypesRegistry$StaticPathNodeTypeProvider", fabPkg + "$LandPathNodeTypesRegistry$StaticPathNodeTypeProvider");
        registerClass("net/fabricmc/fabric/api/registry/LandPathNodeTypesRegistry$DynamicPathNodeTypeProvider", fabPkg + "$LandPathNodeTypesRegistry$DynamicPathNodeTypeProvider");
        registerClass("net/fabricmc/fabric/api/block/BlockPickInteractionAware", fabPkg + "$BlockPickInteractionAware");
        registerClass("net/fabricmc/fabric/api/transfer/v1/item/InventoryStorage", fabPkg + "$InventoryStorage");
        registerClass("net/fabricmc/fabric/api/renderer/v1/RendererAccess", fabPkg + "$RendererAccess");
        registerClass("net/fabricmc/fabric/api/renderer/v1/Renderer", fabPkg + "$Renderer");
        registerClass("net/fabricmc/fabric/api/renderer/v1/material/RenderMaterial", fabPkg + "$RenderMaterial");
        registerClass("net/fabricmc/fabric/api/renderer/v1/material/MaterialFinder", fabPkg + "$MaterialFinder");
        registerClass("net/fabricmc/fabric/api/renderer/v1/material/BlendMode", fabPkg + "$BlendMode");
        registerClass("net/fabricmc/fabric/api/renderer/v1/mesh/Mesh", fabPkg + "$Mesh");
        registerClass("net/fabricmc/fabric/api/renderer/v1/mesh/MeshBuilder", fabPkg + "$MeshBuilder");
        registerClass("net/fabricmc/fabric/api/renderer/v1/mesh/MutableQuadView", fabPkg + "$MutableQuadView");
        registerClass("net/fabricmc/fabric/api/renderer/v1/mesh/QuadEmitter", fabPkg + "$QuadEmitter");
        registerClass("net/fabricmc/fabric/api/renderer/v1/model/FabricBakedModel", fabPkg + "$FabricBakedModel");
        registerClass("net/fabricmc/fabric/api/renderer/v1/render/RenderContext", fabPkg + "$RenderContext");
        registerClass("net/fabricmc/fabric/api/renderer/v1/render/RenderContext$QuadTransform", fabPkg + "$RenderContext$QuadTransform");
        registerClass("net/fabricmc/fabric/api/datagen/v1/FabricDataOutput", fabPkg + "$FabricDataOutput");
        registerClass("net/fabricmc/fabric/api/datagen/v1/provider/FabricTagProvider", fabPkg + "$FabricTagProvider");
        registerClass("net/fabricmc/fabric/api/datagen/v1/provider/FabricTagProvider$FabricTagBuilder", fabPkg + "$FabricTagProvider$FabricTagBuilder");
        registerClass("net/fabricmc/fabric/api/datagen/v1/provider/FabricTagProvider$BlockTagProvider", fabPkg + "$FabricTagProvider$BlockTagProvider");
        registerClass("net/fabricmc/fabric/api/datagen/v1/provider/FabricTagProvider$ItemTagProvider", fabPkg + "$FabricTagProvider$ItemTagProvider");
        registerClass("net/fabricmc/fabric/api/datagen/v1/provider/FabricTagProvider$EntityTypeTagProvider", fabPkg + "$FabricTagProvider$EntityTypeTagProvider");
        registerClass("net/fabricmc/fabric/api/datagen/v1/provider/FabricTagProvider$FluidTagProvider", fabPkg + "$FabricTagProvider$FluidTagProvider");
        registerClass("net/fabricmc/fabric/api/datagen/v1/provider/FabricTagProvider$EnchantmentTagProvider", fabPkg + "$FabricTagProvider$EnchantmentTagProvider");
    }

    private void registerMethodAndFieldRedirects() {
        // Citadel 1.20.1 calls the pre-1.21 SavedDataStorage API. The
        // adapter is intentionally limited to its known data ID and save contract.
        registerMethod(
                "net/minecraft/world/level/storage/SavedDataStorage", "computeIfAbsent",
                "(Ljava/util/function/Function;Ljava/util/function/Supplier;Ljava/lang/String;)Lnet/minecraft/world/level/saveddata/SavedData;",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/mc/LegacyCitadelSavedDataBridge", "computeIfAbsent",
                "(Lnet/minecraft/world/level/storage/SavedDataStorage;Ljava/util/function/Function;Ljava/util/function/Supplier;Ljava/lang/String;)Lnet/minecraft/world/level/saveddata/SavedData;",
                false
        );
        // BlockPos / Vec3i center helpers removed in 26.3 in favor of Vec3.atCenterOf / atBottomCenterOf
        registerMethod(
                "net/minecraft/core/BlockPos", "getCenter", "()Lnet/minecraft/world/phys/Vec3;",
                Opcodes.INVOKESTATIC,
                "net/minecraft/world/phys/Vec3", "atCenterOf", "(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/world/phys/Vec3;",
                false
        );
        registerMethod(
                "net/minecraft/core/Vec3i", "getCenter", "()Lnet/minecraft/world/phys/Vec3;",
                Opcodes.INVOKESTATIC,
                "net/minecraft/world/phys/Vec3", "atCenterOf", "(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/world/phys/Vec3;",
                false
        );
        registerMethod(
                "net/minecraft/core/BlockPos", "getBottomCenter", "()Lnet/minecraft/world/phys/Vec3;",
                Opcodes.INVOKESTATIC,
                "net/minecraft/world/phys/Vec3", "atBottomCenterOf", "(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/world/phys/Vec3;",
                false
        );

        // LivingEntity 3-arg knockback -> 5/6-arg bridge
        registerMethod(
                "net/minecraft/world/entity/LivingEntity", "knockback", "(DDD)V",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/mc/LegacyEntityBridge", "knockback",
                "(Lnet/minecraft/world/entity/LivingEntity;DDD)V",
                false
        );

        // PoseStack & PoseStack$Pose JOML interface widenings / renames in 26.3
        String poseStack = "com/mojang/blaze3d/vertex/PoseStack";
        registerMethod(poseStack, "mulPose", "(Lorg/joml/Quaternionfc;)V", Opcodes.INVOKEVIRTUAL, poseStack, "rotate", "(Lorg/joml/Quaternionfc;)V", false);
        registerMethod(poseStack, "mulPose", "(Lorg/joml/Quaternionf;)V", Opcodes.INVOKEVIRTUAL, poseStack, "rotate", "(Lorg/joml/Quaternionfc;)V", false);
        registerMethod(poseStack, "mulPose", "(Lorg/joml/Matrix4f;)V", Opcodes.INVOKEVIRTUAL, poseStack, "mulPose", "(Lorg/joml/Matrix4fc;)V", false);
        registerMethod(poseStack, "mulPoseMatrix", "(Lorg/joml/Matrix4f;)V", Opcodes.INVOKEVIRTUAL, poseStack, "mulPose", "(Lorg/joml/Matrix4fc;)V", false);
        registerMethod(poseStack, "mulPoseMatrix", "(Lorg/joml/Matrix4fc;)V", Opcodes.INVOKEVIRTUAL, poseStack, "mulPose", "(Lorg/joml/Matrix4fc;)V", false);
        registerMethod(poseStack, "rotateAround", "(Lorg/joml/Quaternionf;FFF)V", Opcodes.INVOKEVIRTUAL, poseStack, "rotateAround", "(Lorg/joml/Quaternionfc;FFF)V", false);
        String poseStackPose = "com/mojang/blaze3d/vertex/PoseStack$Pose";
        registerMethod(poseStackPose, "mulPose", "(Lorg/joml/Matrix4f;)V", Opcodes.INVOKEVIRTUAL, poseStackPose, "mulPose", "(Lorg/joml/Matrix4fc;)V", false);
        registerMethod(poseStackPose, "mulPoseMatrix", "(Lorg/joml/Matrix4f;)V", Opcodes.INVOKEVIRTUAL, poseStackPose, "mulPose", "(Lorg/joml/Matrix4fc;)V", false);
        registerMethod(poseStackPose, "mulPoseMatrix", "(Lorg/joml/Matrix4fc;)V", Opcodes.INVOKEVIRTUAL, poseStackPose, "mulPose", "(Lorg/joml/Matrix4fc;)V", false);
        registerMethod(poseStackPose, "mulPose", "(Lorg/joml/Quaternionf;)V", Opcodes.INVOKEVIRTUAL, poseStackPose, "rotate", "(Lorg/joml/Quaternionfc;)V", false);
        registerMethod(poseStackPose, "mulPose", "(Lorg/joml/Quaternionfc;)V", Opcodes.INVOKEVIRTUAL, poseStackPose, "rotate", "(Lorg/joml/Quaternionfc;)V", false);
        registerMethod(poseStackPose, "rotateAround", "(Lorg/joml/Quaternionf;FFF)V", Opcodes.INVOKEVIRTUAL, poseStackPose, "rotateAround", "(Lorg/joml/Quaternionfc;FFF)V", false);

        // SignText.setColor -> withColor
        String signText = "net/minecraft/world/level/block/entity/SignText";
        String dyeSig = "(Lnet/minecraft/world/item/DyeColor;)L" + signText + ";";
        registerMethod(signText, "setColor", dyeSig, Opcodes.INVOKEVIRTUAL, signText, "withColor", dyeSig, false);

        // RenderTypes glint renames
        String renderTypes = "net/minecraft/client/renderer/rendertype/RenderTypes";
        String renderTypeGetter = "()Lnet/minecraft/client/renderer/rendertype/RenderType;";
        registerMethod(renderTypes, "armorEntityGlint", renderTypeGetter, Opcodes.INVOKESTATIC, renderTypes, "trimmedArmorGlint", renderTypeGetter, false);
        registerMethod(renderTypes, "entityGlint", renderTypeGetter, Opcodes.INVOKESTATIC, renderTypes, "patternedShieldGlint", renderTypeGetter, false);

        // GLFW -> Blaze3D SDL time
        registerMethod("org/lwjgl/glfw/GLFW", "glfwGetTime", "()D", Opcodes.INVOKESTATIC, "com/mojang/blaze3d/Blaze3D", "getTime", "()D", false);

        // InputConstants.Type.KEYSYM -> KEYBOARD
        String icType = "com/mojang/blaze3d/platform/InputConstants$Type";
        String icTypeDesc = "L" + icType + ";";
        registerField(icType, "KEYSYM", icTypeDesc, icType, "KEYBOARD", icTypeDesc);

        // PushReaction constants
        String pushReaction = "net/minecraft/world/level/material/PushReaction";
        String prDesc = "L" + pushReaction + ";";
        registerField(pushReaction, "NORMAL", prDesc, pushReaction, "PUSH_PULL", prDesc);
        registerField(pushReaction, "DESTROY", prDesc, pushReaction, "POPPED", prDesc);
        registerField(pushReaction, "BLOCK", prDesc, pushReaction, "IMMOVEABLE", prDesc);
        registerField(pushReaction, "IGNORE", prDesc, pushReaction, "IGNORE_ENTITY", prDesc);
        registerField(pushReaction, "PUSH_ONLY", prDesc, pushReaction, "PUSH", prDesc);

        // Tag constant typos / explorer map tag renames
        String tagKeyDesc = "Lnet/minecraft/tags/TagKey;";
        registerField("net/minecraft/tags/BlockTags", "CONVERTABLE_TO_MUD", tagKeyDesc, "net/minecraft/tags/BlockTags", "CONVERTIBLE_TO_MUD", tagKeyDesc);
        registerField("net/minecraft/tags/StructureTags", "ON_JUNGLE_EXPLORER_MAPS", tagKeyDesc, "net/minecraft/tags/StructureTags", "ON_JUNGLE_PYRAMID_MAPS", tagKeyDesc);
        registerField("net/minecraft/tags/StructureTags", "ON_SWAMP_EXPLORER_MAPS", tagKeyDesc, "net/minecraft/tags/StructureTags", "ON_SWAMP_HUT_MAPS", tagKeyDesc);
        registerField("net/minecraft/tags/StructureTags", "ON_WOODLAND_EXPLORER_MAPS", tagKeyDesc, "net/minecraft/tags/StructureTags", "ON_WOODLAND_MANSION_MAPS", tagKeyDesc);
        registerField("net/minecraft/tags/StructureTags", "ON_OCEAN_EXPLORER_MAPS", tagKeyDesc, "net/minecraft/tags/StructureTags", "ON_OCEAN_MONUMENT_MAPS", tagKeyDesc);
        registerField("net/minecraft/tags/StructureTags", "ON_TRIAL_CHAMBERS_MAPS", tagKeyDesc, "net/minecraft/tags/StructureTags", "ON_BURIED_TRIAL_CHAMBERS_MAPS", tagKeyDesc);

        // ResourceLocation -> Identifier core member moves (1.21.11 - 26.3)
        String identifierCls = "net/minecraft/resources/Identifier";
        String identifierDesc = "L" + identifierCls + ";";
        String friendlyBuf = "net/minecraft/network/FriendlyByteBuf";
        registerMethod(identifierCls, "isAllowedInResourceLocation", "(C)Z", Opcodes.INVOKESTATIC, identifierCls, "isAllowedInIdentifier", "(C)Z", false);
        registerMethod(friendlyBuf, "writeResourceLocation", "(" + identifierDesc + ")L" + friendlyBuf + ";", Opcodes.INVOKEVIRTUAL, friendlyBuf, "writeIdentifier", "(" + identifierDesc + ")L" + friendlyBuf + ";", false);
        registerMethod(friendlyBuf, "readResourceLocation", "()" + identifierDesc, Opcodes.INVOKEVIRTUAL, friendlyBuf, "readIdentifier", "()" + identifierDesc, false);

        String regSig = "(" + identifierDesc + ")Ljava/lang/Object;";
        String regKeySig = "(Lnet/minecraft/resources/ResourceKey;)Ljava/lang/Object;";
        String safeRegIdSig = "(Lnet/minecraft/core/Registry;" + identifierDesc + ")Ljava/lang/Object;";
        String safeRegKeySig = "(Lnet/minecraft/core/Registry;Lnet/minecraft/resources/ResourceKey;)Ljava/lang/Object;";
        String regBridge = "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge";
        for (String regOwner : new String[]{
                "net/minecraft/core/Registry",
                "net/minecraft/core/DefaultedRegistry",
                "net/minecraft/core/WritableRegistry",
                "net/minecraft/core/MappedRegistry"
        }) {
            registerMethod(regOwner, "get", regSig, Opcodes.INVOKESTATIC, regBridge, "safeRegistryGet", safeRegIdSig, false);
            registerMethod(regOwner, "get", regKeySig, Opcodes.INVOKESTATIC, regBridge, "safeRegistryGet", safeRegKeySig, false);
        }

        // InventoryMenu.BLOCK_ATLAS -> TextureAtlas.LOCATION_BLOCKS (1.21.4+)
        String textureAtlas = "net/minecraft/client/renderer/texture/TextureAtlas";
        registerField("net/minecraft/world/inventory/InventoryMenu", "BLOCK_ATLAS", identifierDesc, textureAtlas, "LOCATION_BLOCKS", identifierDesc);
        registerField("net/minecraft/world/inventory/InventoryMenu", "BLOCK_ATLAS", "Lnet/minecraft/resources/ResourceLocation;", textureAtlas, "LOCATION_BLOCKS", identifierDesc);

        // Furnace BlockEntity field renames (1.21.4+)
        String furnace = "net/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity";
        registerField(furnace, "litTime", "I", furnace, "litTimeRemaining", "I");
        registerField(furnace, "cookingProgress", "I", furnace, "cookingTimer", "I");
        registerField(furnace, "cookingTotalTime", "I", furnace, "cookingTotalTime", "I");

        // EntitySpawnReason.SPAWN_EGG -> SPAWN_ITEM_USE (26.x)
        String spawnReason = "net/minecraft/world/entity/EntitySpawnReason";
        registerField(spawnReason, "SPAWN_EGG", "L" + spawnReason + ";", spawnReason, "SPAWN_ITEM_USE", "L" + spawnReason + ";");

        // GameRules 1.21 keys -> 26.3 GameRule fields & boolean helper
        String gameRules = "net/minecraft/world/level/gamerules/GameRules";
        String gameRuleDesc = "Lnet/minecraft/world/level/gamerules/GameRule;";
        registerField(gameRules, "RULE_MOBGRIEFING", gameRuleDesc, gameRules, "MOB_GRIEFING", gameRuleDesc);
        registerField(gameRules, "RULE_DOMOBLOOT", gameRuleDesc, gameRules, "MOB_DROPS", gameRuleDesc);
        registerField(gameRules, "RULE_KEEPINVENTORY", gameRuleDesc, gameRules, "KEEP_INVENTORY", gameRuleDesc);
        registerField(gameRules, "RULE_DOFIRETICK", gameRuleDesc, gameRules, "FIRE_SPREAD_RADIUS_AROUND_PLAYER", gameRuleDesc);
        registerField(gameRules, "RULE_DOMOBSPAWNING", gameRuleDesc, gameRules, "SPAWN_MOBS", gameRuleDesc);
        registerField(gameRules, "RULE_DAYLIGHT", gameRuleDesc, gameRules, "ADVANCE_TIME", gameRuleDesc);
        registerField(gameRules, "RULE_WEATHER_CYCLE", gameRuleDesc, gameRules, "ADVANCE_WEATHER", gameRuleDesc);
        registerField(gameRules, "RULE_NATURAL_REGENERATION", gameRuleDesc, gameRules, "NATURAL_HEALTH_REGENERATION", gameRuleDesc);
        registerField(gameRules, "RULE_FALL_DAMAGE", gameRuleDesc, gameRules, "FALL_DAMAGE", gameRuleDesc);
        registerField(gameRules, "RULE_FIRE_DAMAGE", gameRuleDesc, gameRules, "FIRE_DAMAGE", gameRuleDesc);
        registerField(gameRules, "RULE_RANDOMTICKING", gameRuleDesc, gameRules, "RANDOM_TICK_SPEED", gameRuleDesc);
        registerMethod(
                gameRules, "getBoolean", "(" + gameRuleDesc + ")Z",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge$GameRulesHelper", "getBoolean",
                "(L" + gameRules + ";" + gameRuleDesc + ")Z",
                false
        );

        // DirectionProperty -> EnumProperty factory redirects
        String enumProp = "net/minecraft/world/level/block/state/properties/EnumProperty";
        String dirHelper = "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge$DirectionPropertyHelper";
        String enumPropRet = "L" + enumProp + ";";
        registerMethod(enumProp, "create", "(Ljava/lang/String;)" + enumPropRet, Opcodes.INVOKESTATIC, dirHelper, "create", "(Ljava/lang/String;)" + enumPropRet, false);
        registerMethod(enumProp, "create", "(Ljava/lang/String;Ljava/util/function/Predicate;)" + enumPropRet, Opcodes.INVOKESTATIC, dirHelper, "create", "(Ljava/lang/String;Ljava/util/function/Predicate;)" + enumPropRet, false);
        registerMethod(enumProp, "create", "(Ljava/lang/String;[Lnet/minecraft/core/Direction;)" + enumPropRet, Opcodes.INVOKESTATIC, dirHelper, "create", "(Ljava/lang/String;[Lnet/minecraft/core/Direction;)" + enumPropRet, false);
        registerMethod(enumProp, "create", "(Ljava/lang/String;Ljava/util/Collection;)" + enumPropRet, Opcodes.INVOKESTATIC, dirHelper, "create", "(Ljava/lang/String;Ljava/util/Collection;)" + enumPropRet, false);

        // RenderType 1.21 static factories moved -> RenderTypes / RenderTypeHelper in 26.3
        String rt = "net/minecraft/client/renderer/rendertype/RenderType";
        String rts = "net/minecraft/client/renderer/rendertype/RenderTypes";
        String rtHelper = "io/github/mcbridge/shim/mc/LegacyClientShims$RenderTypeHelper";
        String rtRet = "L" + rt + ";";
        String idToRt = "(" + identifierDesc + ")" + rtRet;
        for (String name : new String[]{
                "entitySolid", "entityCutout", "entityTranslucent", "entityTranslucentCull",
                "entityTranslucentEmissive", "eyes", "outline", "armorCutoutNoCull", "entityShadow"
        }) {
            registerMethod(rt, name, idToRt, Opcodes.INVOKESTATIC, rts, name, idToRt, false);
        }
        for (String rtOwner : new String[]{
                rt,
                rts,
                "net/minecraft/client/renderer/RenderType"
        }) {
            registerMethod(rtOwner, "entityCutoutNoCull", idToRt,
                    Opcodes.INVOKESTATIC, "io/github/mcbridge/shim/mc/LegacyClientShims", "entityCutoutNoCull", idToRt, false);
            registerMethod(rtOwner, "entityCutoutNoCull", "(" + identifierDesc + "Z)" + rtRet,
                    Opcodes.INVOKESTATIC, "io/github/mcbridge/shim/mc/LegacyClientShims", "entityCutoutNoCull", "(" + identifierDesc + "Z)" + rtRet, false);
            registerMethod(rtOwner, "itemEntityTranslucentCull", idToRt, Opcodes.INVOKESTATIC, rts, "itemTranslucent", idToRt, false);
            registerMethod(rtOwner, "entityTranslucentCullItemTarget", idToRt, Opcodes.INVOKESTATIC, rts, "itemTranslucent", idToRt, false);
            registerMethod(rtOwner, "entitySmoothCutout", idToRt, Opcodes.INVOKESTATIC, rts, "entityCutout", idToRt, false);
            registerMethod(rtOwner, "entityNoOutline", idToRt, Opcodes.INVOKESTATIC, rts, "entityCutout", idToRt, false);
            registerMethod(rtOwner, "energySwirl", "(" + identifierDesc + "FF)" + rtRet, Opcodes.INVOKESTATIC, rts, "energySwirl", "(" + identifierDesc + "FF)" + rtRet, false);
            registerMethod(rtOwner, "leash", "()" + rtRet, Opcodes.INVOKESTATIC, rts, "leash", "()" + rtRet, false);
            registerMethod(rtOwner, "waterMask", "()" + rtRet, Opcodes.INVOKESTATIC, rts, "waterMask", "()" + rtRet, false);
            registerMethod(rtOwner, "lines", "()" + rtRet, Opcodes.INVOKESTATIC, rts, "lines", "()" + rtRet, false);
            registerMethod(rtOwner, "solid", "()" + rtRet, Opcodes.INVOKESTATIC, rts, "solidMovingBlock", "()" + rtRet, false);
            registerMethod(rtOwner, "translucent", "()" + rtRet, Opcodes.INVOKESTATIC, rts, "translucentMovingBlock", "()" + rtRet, false);
            registerMethod(rtOwner, "armorEntityGlint", "()" + rtRet, Opcodes.INVOKESTATIC, rts, "trimmedArmorGlint", "()" + rtRet, false);
            registerMethod(rtOwner, "entityGlint", "()" + rtRet, Opcodes.INVOKESTATIC, rts, "patternedShieldGlint", "()" + rtRet, false);
            registerMethod(rtOwner, "guiOverlay", "()" + rtRet, Opcodes.INVOKESTATIC, rtHelper, "gui", "()" + rtRet, false);
        }
        registerMethod(rt, "entityCutout", "(" + identifierDesc + "Z)" + rtRet, Opcodes.INVOKESTATIC, rts, "entityCutout", "(" + identifierDesc + "Z)" + rtRet, false);
        registerMethod(rt, "entityTranslucent", "(" + identifierDesc + "Z)" + rtRet, Opcodes.INVOKESTATIC, rts, "entityTranslucent", "(" + identifierDesc + "Z)" + rtRet, false);
        registerMethod(rt, "lightning", "()" + rtRet, Opcodes.INVOKESTATIC, rts, "lightning", "()" + rtRet, false);
        registerMethod(rt, "cutout", "()" + rtRet, Opcodes.INVOKESTATIC, rtHelper, "cutout", "()" + rtRet, false);
        registerMethod(rt, "gui", "()" + rtRet, Opcodes.INVOKESTATIC, rtHelper, "gui", "()" + rtRet, false);
        registerMethod(rt, "debugLineStrip", "(D)" + rtRet, Opcodes.INVOKESTATIC, rtHelper, "debugLineStrip", "(D)" + rtRet, false);
        registerMethod(rt, "beaconBeam", "(" + identifierDesc + "Z)" + rtRet, Opcodes.INVOKESTATIC, rtHelper, "beaconBeam", "(" + identifierDesc + "Z)" + rtRet, false);
        registerMethod(rt, "draw", "(Lcom/mojang/blaze3d/vertex/MeshData;)V", Opcodes.INVOKESTATIC, rtHelper, "draw", "(" + rtRet + "Lcom/mojang/blaze3d/vertex/MeshData;)V", false);
        registerMethod(rt, "clearRenderState", "()V", Opcodes.INVOKESTATIC, rtHelper, "clearRenderState", "(" + rtRet + ")V", false);
        registerMethod(rt, "setupRenderState", "()V", Opcodes.INVOKESTATIC, rtHelper, "setupRenderState", "(" + rtRet + ")V", false);

        // Fabric API v1->v2 convention tag field & ClassTinkerers safe enum resolution
        registerField(
                "net/fabricmc/fabric/api/tag/convention/v2/ConventionalItemTags", "SHEARS", tagKeyDesc,
                "net/fabricmc/fabric/api/tag/convention/v2/ConventionalItemTags", "SHEAR_TOOLS", tagKeyDesc
        );
        registerMethod(
                "com/chocohead/mm/api/ClassTinkerers", "getEnum", "(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/Enum;",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/fabric/LegacyFabricApiBridge", "safeGetEnum", "(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/Enum;",
                false
        );
        registerField(
                "net/minecraft/core/registries/Registries", "ARMOR_MATERIAL", "Lnet/minecraft/resources/ResourceKey;",
                "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacyArmorMaterials", "ARMOR_MATERIAL_REGISTRY", "Lnet/minecraft/resources/ResourceKey;"
        );
        registerField(
                "net/minecraft/core/registries/Registries", "CONFIGURED_FEATURE", "Lnet/minecraft/resources/ResourceKey;",
                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge", "CONFIGURED_FEATURE_REGISTRY", "Lnet/minecraft/resources/ResourceKey;"
        );
        registerField(
                "net/minecraft/core/registries/Registries", "CONFIGURED_CARVER", "Lnet/minecraft/resources/ResourceKey;",
                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge", "CONFIGURED_CARVER_REGISTRY", "Lnet/minecraft/resources/ResourceKey;"
        );
        registerField(
                "net/minecraft/core/registries/Registries", "LOOT_NUMBER_PROVIDER_TYPE", "Lnet/minecraft/resources/ResourceKey;",
                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge", "LOOT_NUMBER_PROVIDER_TYPE_REGISTRY", "Lnet/minecraft/resources/ResourceKey;"
        );
        String amDesc = "Lnet/minecraft/world/item/equipment/ArmorMaterial;";
        String legacyAm = "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacyArmorMaterials";
        registerField(legacyAm, "CHAIN", amDesc, "net/minecraft/world/item/equipment/ArmorMaterials", "CHAINMAIL", amDesc);
        registerField(legacyAm, "TURTLE", amDesc, "net/minecraft/world/item/equipment/ArmorMaterials", "TURTLE_SCUTE", amDesc);
        registerField(legacyAm, "ARMADILLO", amDesc, "net/minecraft/world/item/equipment/ArmorMaterials", "ARMADILLO_SCUTE", amDesc);
        registerMethod(
                "net/minecraft/world/item/crafting/ShapedRecipePattern", "setCraftingSize", "(II)V",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge", "setCraftingSize", "(II)V",
                false
        );

        // NeoForge Tag create(Identifier) helpers
        String capCls = "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge";
        String idToTag = "(" + identifierDesc + ")" + tagKeyDesc;
        registerMethod("net/minecraft/tags/ItemTags", "create", idToTag, Opcodes.INVOKESTATIC, capCls, "createItemTag", idToTag, false);
        registerMethod("net/minecraft/tags/BlockTags", "create", idToTag, Opcodes.INVOKESTATIC, capCls, "createBlockTag", idToTag, false);
        registerMethod("net/minecraft/tags/EntityTypeTags", "create", idToTag, Opcodes.INVOKESTATIC, capCls, "createEntityTypeTag", idToTag, false);
        registerMethod("net/minecraft/tags/FluidTags", "create", idToTag, Opcodes.INVOKESTATIC, capCls, "createFluidTag", idToTag, false);
        registerMethod("net/minecraft/tags/BiomeTags", "create", idToTag, Opcodes.INVOKESTATIC, capCls, "createBiomeTag", idToTag, false);

        // Constructor -> static factory rewrites for private/removed public constructors (Identifier, KeyMapping, ArmorMaterial)
        String idHelper = "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge$IdentifierHelper";
        registerConstructorFactory(
                identifierCls, "(Ljava/lang/String;Ljava/lang/String;)V",
                idHelper, "of", "(Ljava/lang/String;Ljava/lang/String;)" + identifierDesc
        );
        registerConstructorFactory(
                identifierCls, "(Ljava/lang/String;)V",
                idHelper, "parse", "(Ljava/lang/String;)" + identifierDesc
        );

        String guiBridge = "io/github/mcbridge/shim/forge/LegacyClientExtensionsAndGuiBridge";
        String keyCtxDesc = "L" + guiBridge + "$IKeyConflictContext;";
        String keyModDesc = "L" + guiBridge + "$KeyModifier;";
        String inputTypeDesc = "Lcom/mojang/blaze3d/platform/InputConstants$Type;";
        String inputKeyDesc = "Lcom/mojang/blaze3d/platform/InputConstants$Key;";
        String keyCatDesc = "Lnet/minecraft/client/KeyMapping$Category;";
        String keyRetDesc = "Lnet/minecraft/client/KeyMapping;";
        registerConstructorFactory(
                "net/minecraft/client/KeyMapping",
                "(Ljava/lang/String;" + keyCtxDesc + inputTypeDesc + "I" + keyCatDesc + ")V",
                guiBridge, "createKeyMapping",
                "(Ljava/lang/String;" + keyCtxDesc + inputTypeDesc + "I" + keyCatDesc + ")" + keyRetDesc
        );
        registerConstructorFactory(
                "net/minecraft/client/KeyMapping",
                "(Ljava/lang/String;" + keyCtxDesc + inputKeyDesc + keyCatDesc + ")V",
                guiBridge, "createKeyMapping",
                "(Ljava/lang/String;" + keyCtxDesc + inputKeyDesc + keyCatDesc + ")" + keyRetDesc
        );
        registerConstructorFactory(
                "net/minecraft/client/KeyMapping",
                "(Ljava/lang/String;" + keyCtxDesc + keyModDesc + inputKeyDesc + keyCatDesc + ")V",
                guiBridge, "createKeyMapping",
                "(Ljava/lang/String;" + keyCtxDesc + keyModDesc + inputKeyDesc + keyCatDesc + ")" + keyRetDesc
        );
        registerConstructorFactory(
                "net/minecraft/world/level/saveddata/maps/MapDecorationType",
                "(Lnet/minecraft/resources/Identifier;ZIZZ)V",
                "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge", "createMapDecorationType",
                "(Lnet/minecraft/resources/Identifier;ZIZZ)Lnet/minecraft/world/level/saveddata/maps/MapDecorationType;"
        );
        registerConstructorFactory(
                "net/minecraft/world/level/block/entity/BlockEntityType",
                "(Lnet/minecraft/world/level/block/entity/BlockEntityType$BlockEntitySupplier;[Lnet/minecraft/world/level/block/Block;)V",
                "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge", "createBlockEntityType",
                "(Lnet/minecraft/world/level/block/entity/BlockEntityType$BlockEntitySupplier;[Lnet/minecraft/world/level/block/Block;)Lnet/minecraft/world/level/block/entity/BlockEntityType;"
        );
        registerConstructorFactory(
                "net/minecraft/client/KeyMapping",
                "(Ljava/lang/String;" + keyCtxDesc + keyModDesc + inputTypeDesc + "I" + keyCatDesc + ")V",
                guiBridge, "createKeyMapping",
                "(Ljava/lang/String;" + keyCtxDesc + keyModDesc + inputTypeDesc + "I" + keyCatDesc + ")" + keyRetDesc
        );
        registerConstructorFactory(
                "net/minecraft/client/KeyMapping",
                "(Ljava/lang/String;" + keyCtxDesc + inputTypeDesc + "ILjava/lang/String;)V",
                guiBridge, "createKeyMappingLegacy",
                "(Ljava/lang/String;" + keyCtxDesc + inputTypeDesc + "ILjava/lang/String;)" + keyRetDesc
        );
        registerConstructorFactory(
                "net/minecraft/client/KeyMapping",
                "(Ljava/lang/String;" + keyCtxDesc + keyModDesc + inputTypeDesc + "ILjava/lang/String;)V",
                guiBridge, "createKeyMappingLegacy",
                "(Ljava/lang/String;" + keyCtxDesc + keyModDesc + inputTypeDesc + "ILjava/lang/String;)" + keyRetDesc
        );
        String clientShims = "io/github/mcbridge/shim/mc/LegacyClientShims";
        registerConstructorFactory(
                "net/minecraft/client/KeyMapping",
                "(Ljava/lang/String;ILjava/lang/String;)V",
                clientShims, "createKeyMapping",
                "(Ljava/lang/String;ILjava/lang/String;)" + keyRetDesc
        );
        registerConstructorFactory(
                "net/minecraft/client/KeyMapping",
                "(Ljava/lang/String;" + inputTypeDesc + "ILjava/lang/String;)V",
                clientShims, "createKeyMapping",
                "(Ljava/lang/String;" + inputTypeDesc + "ILjava/lang/String;)" + keyRetDesc
        );
        registerConstructorFactory(
                "net/minecraft/client/KeyMapping",
                "(Ljava/lang/String;I" + keyCatDesc + ")V",
                clientShims, "createKeyMapping",
                "(Ljava/lang/String;I" + keyCatDesc + ")" + keyRetDesc
        );
        registerConstructorFactory(
                "net/minecraft/client/KeyMapping",
                "(Ljava/lang/String;" + inputTypeDesc + "I" + keyCatDesc + ")V",
                clientShims, "createKeyMapping",
                "(Ljava/lang/String;" + inputTypeDesc + "I" + keyCatDesc + ")" + keyRetDesc
        );
        registerConstructorFactory(
                "net/minecraft/client/KeyMapping",
                "(Ljava/lang/String;" + inputTypeDesc + "I" + keyCatDesc + "I)V",
                clientShims, "createKeyMapping",
                "(Ljava/lang/String;" + inputTypeDesc + "I" + keyCatDesc + "I)" + keyRetDesc
        );
        String optCls = "net/minecraft/client/OptionInstance";
        String optDesc = "L" + optCls + ";";
        String optTooltip = "L" + optCls + "$TooltipSupplier;";
        String optCap = "L" + optCls + "$CaptionBasedToString;";
        String optValSet = "L" + optCls + "$ValueSet;";
        registerConstructorFactory(
                optCls,
                "(Ljava/lang/String;" + optTooltip + optCap + optValSet + "Ljava/lang/Object;Ljava/util/function/Consumer;)V",
                clientShims, "createOptionInstance",
                "(Ljava/lang/String;" + optTooltip + optCap + optValSet + "Ljava/lang/Object;Ljava/util/function/Consumer;)" + optDesc
        );
        registerConstructorFactory(
                optCls,
                "(Ljava/lang/String;" + optTooltip + optCap + optValSet + "Lcom/mojang/serialization/Codec;Ljava/lang/Object;Ljava/util/function/Consumer;)V",
                clientShims, "createOptionInstance",
                "(Ljava/lang/String;" + optTooltip + optCap + optValSet + "Lcom/mojang/serialization/Codec;Ljava/lang/Object;Ljava/util/function/Consumer;)" + optDesc
        );
        String spriteMat = "Lnet/minecraft/client/resources/model/sprite/Material;";
        String fluidTintDesc = "L" + guiBridge + "$FluidTintSource;";
        registerConstructorFactory(
                "net/minecraft/client/renderer/block/FluidModel$Unbaked",
                "(" + spriteMat + spriteMat + spriteMat + fluidTintDesc + ")V",
                guiBridge, "createFluidUnbakedModel",
                "(" + spriteMat + spriteMat + spriteMat + fluidTintDesc + ")Lnet/minecraft/client/renderer/block/FluidModel$Unbaked;"
        );

        String toolsBridge = "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems";
        registerConstructorFactory(
                "net/minecraft/world/item/equipment/ArmorMaterial",
                "(Ljava/util/Map;ILnet/minecraft/core/Holder;Ljava/util/function/Supplier;Ljava/util/List;FF)V",
                toolsBridge, "createArmorMaterial",
                "(Ljava/util/Map;ILnet/minecraft/core/Holder;Ljava/util/function/Supplier;Ljava/util/List;FF)Lnet/minecraft/world/item/equipment/ArmorMaterial;"
        );
        registerConstructorFactory(
                "net/minecraft/world/level/block/entity/BannerPattern",
                "(Ljava/lang/String;)V",
                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge", "createBannerPattern",
                "(Ljava/lang/String;)Lnet/minecraft/world/level/block/entity/BannerPattern;"
        );
        registerConstructorFactory(
                "net/minecraft/world/item/Item$Properties",
                "()V",
                toolsBridge, "createItemProperties",
                "()Lnet/minecraft/world/item/Item$Properties;"
        );
        registerConstructorFactory(
                "net/minecraft/world/item/SpawnEggItem",
                "(Lnet/minecraft/world/entity/EntityType;IILnet/minecraft/world/item/Item$Properties;)V",
                toolsBridge, "createSpawnEggItem",
                "(Lnet/minecraft/world/entity/EntityType;IILnet/minecraft/world/item/Item$Properties;)Lnet/minecraft/world/item/SpawnEggItem;"
        );
        registerConstructorFactory(
                "net/minecraft/world/item/SpawnEggItem",
                "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/item/Item$Properties;)V",
                toolsBridge, "createSpawnEggItem",
                "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/item/Item$Properties;)Lnet/minecraft/world/item/SpawnEggItem;"
        );
        String wgBridge = "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge";
        registerConstructorFactory(
                "net/minecraft/world/level/block/LeavesBlock",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)V",
                wgBridge, "createLeavesBlock",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)Lnet/minecraft/world/level/block/LeavesBlock;"
        );
        registerConstructorFactory(
                "net/minecraft/world/level/block/LeavesBlock",
                "(FLnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)V",
                wgBridge, "createLeavesBlock",
                "(FLnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)Lnet/minecraft/world/level/block/LeavesBlock;"
        );
        registerConstructorFactory(
                "net/minecraft/world/level/block/UntintedParticleLeavesBlock",
                "(FLnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)V",
                wgBridge, "createUntintedParticleLeavesBlock",
                "(FLnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)Lnet/minecraft/world/level/block/UntintedParticleLeavesBlock;"
        );
        registerConstructorFactory(
                "net/minecraft/world/level/block/grower/TreeGrower",
                "(Ljava/lang/String;Ljava/util/Optional;Ljava/util/Optional;Ljava/util/Optional;)V",
                wgBridge, "createTreeGrower",
                "(Ljava/lang/String;Ljava/util/Optional;Ljava/util/Optional;Ljava/util/Optional;)Lnet/minecraft/world/level/block/grower/TreeGrower;"
        );
        registerConstructorFactory(
                "net/minecraft/world/level/block/grower/TreeGrower",
                "(Ljava/lang/String;FLjava/util/Optional;Ljava/util/Optional;Ljava/util/Optional;Ljava/util/Optional;Ljava/util/Optional;Ljava/util/Optional;)V",
                wgBridge, "createTreeGrower",
                "(Ljava/lang/String;FLjava/util/Optional;Ljava/util/Optional;Ljava/util/Optional;Ljava/util/Optional;Ljava/util/Optional;Ljava/util/Optional;)Lnet/minecraft/world/level/block/grower/TreeGrower;"
        );
        registerConstructorFactory(
                "net/minecraft/world/level/block/FlowerPotBlock",
                "(Ljava/util/function/Supplier;Ljava/util/function/Supplier;Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)V",
                wgBridge, "createFlowerPotBlock",
                "(Ljava/util/function/Supplier;Ljava/util/function/Supplier;Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)Lnet/minecraft/world/level/block/FlowerPotBlock;"
        );
        registerConstructorFactory(
                "net/minecraft/world/effect/MobEffect",
                "(Lnet/minecraft/world/effect/MobEffectCategory;ILjava/util/function/Function;)V",
                wgBridge, "createMobEffect",
                "(Lnet/minecraft/world/effect/MobEffectCategory;ILjava/util/function/Function;)Lnet/minecraft/world/effect/MobEffect;"
        );
        String vtBridge = "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge";
        String tplCls = "net/minecraft/world/item/ItemStackTemplate";
        String tplRet = "Lnet/minecraft/world/item/ItemStackTemplate;";
        String holderDesc = "Lnet/minecraft/core/Holder;";
        String patchDesc = "Lnet/minecraft/core/component/DataComponentPatch;";
        for (String ctorDesc : new String[]{
                "(" + holderDesc + ")V",
                "(" + holderDesc + "I)V",
                "(" + holderDesc + patchDesc + ")V",
                "(Lnet/minecraft/world/item/Item;I" + patchDesc + ")V"
        }) {
            String retDesc = ctorDesc.substring(0, ctorDesc.length() - 1) + tplRet;
            registerConstructorFactory(tplCls, ctorDesc, vtBridge, "createItemStackTemplate", retDesc);
        }
        String vpCls = "net/minecraft/world/entity/npc/villager/VillagerProfession";
        String vpRet = "Lnet/minecraft/world/entity/npc/villager/VillagerProfession;";
        String vpTail = "Ljava/util/function/Predicate;Ljava/util/function/Predicate;Lcom/google/common/collect/ImmutableSet;Lcom/google/common/collect/ImmutableSet;Lnet/minecraft/sounds/SoundEvent;)";
        registerConstructorFactory(vpCls, "(Ljava/lang/String;" + vpTail + "V", vtBridge, "createVillagerProfession", "(Ljava/lang/String;" + vpTail + vpRet);
        registerConstructorFactory(vpCls, "(Lnet/minecraft/network/chat/Component;" + vpTail + "V", vtBridge, "createVillagerProfession", "(Lnet/minecraft/network/chat/Component;" + vpTail + vpRet);
        String bspCls = "net/minecraft/world/level/levelgen/feature/stateproviders/BlockStateProvider";
        registerMethod(
                bspCls, "simple",
                "(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/levelgen/feature/stateproviders/SimpleStateProvider;",
                Opcodes.INVOKESTATIC,
                bspCls, "of",
                "(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/levelgen/feature/stateproviders/SimpleStateProvider;",
                true
        );
        registerMethod(
                bspCls, "simple",
                "(Lnet/minecraft/world/level/block/Block;)Lnet/minecraft/world/level/levelgen/feature/stateproviders/SimpleStateProvider;",
                Opcodes.INVOKESTATIC,
                bspCls, "of",
                "(Lnet/minecraft/world/level/block/Block;)Lnet/minecraft/world/level/levelgen/feature/stateproviders/SimpleStateProvider;",
                true
        );
        registerMethod(
                bspCls, "of",
                "(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/levelgen/feature/stateproviders/SimpleStateProvider;",
                Opcodes.INVOKESTATIC,
                bspCls, "of",
                "(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/levelgen/feature/stateproviders/SimpleStateProvider;",
                true
        );
        registerMethod(
                bspCls, "of",
                "(Lnet/minecraft/world/level/block/Block;)Lnet/minecraft/world/level/levelgen/feature/stateproviders/SimpleStateProvider;",
                Opcodes.INVOKESTATIC,
                bspCls, "of",
                "(Lnet/minecraft/world/level/block/Block;)Lnet/minecraft/world/level/levelgen/feature/stateproviders/SimpleStateProvider;",
                true
        );
        registerField(
                bspCls, "CODEC", "Lcom/mojang/serialization/Codec;",
                bspCls, "DIRECT_CODEC", "Lcom/mojang/serialization/Codec;"
        );
        registerMethod(
                bspCls, "getState",
                "(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
                Opcodes.INVOKEINTERFACE,
                bspCls, "getState",
                "(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
                true
        );
        registerMethod(
                bspCls, "getState",
                "(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
                Opcodes.INVOKEINTERFACE,
                bspCls, "getState",
                "(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
                true
        );
        registerMethod(
                "net/minecraft/world/level/block/FlowerPotBlock", "addPlant",
                "(Lnet/minecraft/resources/Identifier;Ljava/util/function/Supplier;)V",
                Opcodes.INVOKESTATIC,
                wgBridge, "addFlowerPotPlant",
                "(Lnet/minecraft/world/level/block/FlowerPotBlock;Lnet/minecraft/resources/Identifier;Ljava/util/function/Supplier;)V",
                false
        );
        registerMethod(
                "net/minecraft/world/level/block/FlowerPotBlock", "getEmptyPot",
                "()Lnet/minecraft/world/level/block/FlowerPotBlock;",
                Opcodes.INVOKESTATIC,
                wgBridge, "getEmptyPot",
                "(Lnet/minecraft/world/level/block/FlowerPotBlock;)Lnet/minecraft/world/level/block/FlowerPotBlock;",
                false
        );
        registerMethod(
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties", "of",
                "()Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                Opcodes.INVOKESTATIC,
                toolsBridge, "createBlockProperties",
                "()Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                false
        );
        registerMethod(
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties", "ofFullCopy",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                Opcodes.INVOKESTATIC,
                toolsBridge, "createBlockPropertiesCopy",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                false
        );
        registerMethod(
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties", "ofLegacyCopy",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                Opcodes.INVOKESTATIC,
                toolsBridge, "createBlockPropertiesLegacyCopy",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                false
        );
        registerMethod(
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties", "copy",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                Opcodes.INVOKESTATIC,
                toolsBridge, "createBlockPropertiesCopy",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                false
        );
        registerMethod(
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties", "noCollission",
                "()Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                Opcodes.INVOKEVIRTUAL,
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties", "noCollision",
                "()Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                false
        );
        registerMethod(
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties", "isViewBlocking",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour$StatePredicate;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge", "adaptViewBlocking",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;Lnet/minecraft/world/level/block/state/BlockBehaviour$StatePredicate;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                false
        );
        registerMethod(
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties", "emissiveRendering",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour$StatePredicate;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge", "adaptEmissiveRendering",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;Lnet/minecraft/world/level/block/state/BlockBehaviour$StatePredicate;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                false
        );
        registerMethod(
                "net/minecraft/commands/synchronization/ArgumentTypeInfos", "registerByClass",
                "(Ljava/lang/Class;Lnet/minecraft/commands/synchronization/ArgumentTypeInfo;)Lnet/minecraft/commands/synchronization/ArgumentTypeInfo;",
                Opcodes.INVOKESTATIC,
                capCls, "registerArgumentTypeByClass",
                "(Ljava/lang/Class;Lnet/minecraft/commands/synchronization/ArgumentTypeInfo;)Lnet/minecraft/commands/synchronization/ArgumentTypeInfo;",
                false
        );
        registerMethod(
                "net/minecraft/ChatFormatting", "getColor",
                "()Ljava/lang/Integer;",
                Opcodes.INVOKESTATIC,
                vtBridge, "chatFormattingColor",
                "(Lnet/minecraft/ChatFormatting;)Ljava/lang/Integer;",
                false
        );
        registerMethod(
                "net/minecraft/ChatFormatting", "getId",
                "()I",
                Opcodes.INVOKESTATIC,
                vtBridge, "chatFormattingId",
                "(Lnet/minecraft/ChatFormatting;)I",
                false
        );
        registerMethod(
                "net/minecraft/ChatFormatting", "isColor",
                "()Z",
                Opcodes.INVOKESTATIC,
                vtBridge, "chatFormattingIsColor",
                "(Lnet/minecraft/ChatFormatting;)Z",
                false
        );
        registerMethod(
                "net/minecraft/ChatFormatting", "isFormat",
                "()Z",
                Opcodes.INVOKESTATIC,
                vtBridge, "chatFormattingIsFormat",
                "(Lnet/minecraft/ChatFormatting;)Z",
                false
        );
        registerMethod(
                "net/minecraft/ChatFormatting", "getName",
                "()Ljava/lang/String;",
                Opcodes.INVOKESTATIC,
                vtBridge, "chatFormattingName",
                "(Lnet/minecraft/ChatFormatting;)Ljava/lang/String;",
                false
        );
        String foodBuilderCls = "net/minecraft/world/food/FoodProperties$Builder";
        String foodBuilderDesc = "L" + foodBuilderCls + ";";
        registerMethod(
                foodBuilderCls, "effect", "(Ljava/util/function/Supplier;F)" + foodBuilderDesc,
                Opcodes.INVOKESTATIC,
                capCls, "foodEffect", "(" + foodBuilderDesc + "Ljava/lang/Object;F)" + foodBuilderDesc,
                false
        );
        registerMethod(
                foodBuilderCls, "effect", "(Lnet/minecraft/world/effect/MobEffectInstance;F)" + foodBuilderDesc,
                Opcodes.INVOKESTATIC,
                capCls, "foodEffect", "(" + foodBuilderDesc + "Ljava/lang/Object;F)" + foodBuilderDesc,
                false
        );
        registerMethod(
                foodBuilderCls, "fast", "()" + foodBuilderDesc,
                Opcodes.INVOKESTATIC,
                capCls, "foodIdentity", "(" + foodBuilderDesc + ")" + foodBuilderDesc,
                false
        );
        registerMethod(
                foodBuilderCls, "meat", "()" + foodBuilderDesc,
                Opcodes.INVOKESTATIC,
                capCls, "foodIdentity", "(" + foodBuilderDesc + ")" + foodBuilderDesc,
                false
        );
        registerMethod(
                foodBuilderCls, "saturationMod", "(F)" + foodBuilderDesc,
                Opcodes.INVOKEVIRTUAL,
                foodBuilderCls, "saturationModifier", "(F)" + foodBuilderDesc,
                false
        );
        registerMethod(
                foodBuilderCls, "alwaysEat", "()" + foodBuilderDesc,
                Opcodes.INVOKEVIRTUAL,
                foodBuilderCls, "alwaysEdible", "()" + foodBuilderDesc,
                false
        );

        // ResourceKey.location() -> identifier(), EntityType$Builder.build(String), NeoForge Item.Properties.component(Supplier, Object)
        registerMethod(
                "net/minecraft/resources/ResourceKey", "location", "()" + identifierDesc,
                Opcodes.INVOKEVIRTUAL,
                "net/minecraft/resources/ResourceKey", "identifier", "()" + identifierDesc,
                false
        );
        String rcCls = "net/minecraft/core/registries/codec/RegistryCodecs";
        String hlRet = "Lcom/mojang/serialization/Codec;";
        for (String hlDesc : new String[]{
                "(Lnet/minecraft/resources/ResourceKey;)" + hlRet,
                "(Lnet/minecraft/resources/ResourceKey;Z)" + hlRet,
                "(Lnet/minecraft/resources/ResourceKey;Lcom/mojang/serialization/Codec;)" + hlRet,
                "(Lnet/minecraft/resources/ResourceKey;Lcom/mojang/serialization/Codec;Z)" + hlRet
        }) {
            registerMethod(rcCls, "homogeneousList", hlDesc, Opcodes.INVOKESTATIC, rcCls, "holderSet", hlDesc, false);
        }
        String vtCls = "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge";
        String rFileCls = "net/minecraft/core/registries/codec/RegistryFileCodec";
        String rFileDesc2 = "(Lnet/minecraft/resources/ResourceKey;Lcom/mojang/serialization/Codec;)L" + rFileCls + ";";
        String rFileDesc3 = "(Lnet/minecraft/resources/ResourceKey;Lcom/mojang/serialization/Codec;Z)L" + rFileCls + ";";
        registerMethod(rFileCls, "create", rFileDesc2, Opcodes.INVOKESTATIC, vtCls, "createRegistryFileCodec", rFileDesc2, false);
        registerMethod(rFileCls, "create", rFileDesc3, Opcodes.INVOKESTATIC, vtCls, "createRegistryFileCodec", rFileDesc3, false);
        String rFixedCls = "net/minecraft/core/registries/codec/RegistryFixedCodec";
        String rFixedDesc = "(Lnet/minecraft/resources/ResourceKey;)L" + rFixedCls + ";";
        registerMethod(rFixedCls, "create", rFixedDesc, Opcodes.INVOKESTATIC, vtCls, "createRegistryFixedCodec", rFixedDesc, false);
        registerMethod(
                "net/minecraft/core/NonNullList", "codecOf",
                "(Lcom/mojang/serialization/Codec;)Lcom/mojang/serialization/Codec;",
                Opcodes.INVOKESTATIC,
                vtCls, "nonNullListCodec", "(Lcom/mojang/serialization/Codec;)Lcom/mojang/serialization/Codec;",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/EntityType$Builder", "build", "(Ljava/lang/String;)Lnet/minecraft/world/entity/EntityType;",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge", "buildEntityType", "(Lnet/minecraft/world/entity/EntityType$Builder;Ljava/lang/String;)Lnet/minecraft/world/entity/EntityType;",
                false
        );
        String boatFactoryDesc = "(Ljava/util/function/Supplier;)Lnet/minecraft/world/entity/EntityType$EntityFactory;";
        for (String etOwner : new String[]{"net/minecraft/world/entity/EntityType", "net/minecraft/world/entity/EntityTypes"}) {
            for (String m : new String[]{"boatFactory", "chestBoatFactory", "raftFactory", "chestRaftFactory"}) {
                registerMethod(etOwner, m, boatFactoryDesc, Opcodes.INVOKESTATIC, vtCls, m, boatFactoryDesc, false);
            }
        }
        registerMethod(
                "net/minecraft/world/entity/EntityType$Builder", "setShouldReceiveVelocityUpdates", "(Z)Lnet/minecraft/world/entity/EntityType$Builder;",
                Opcodes.INVOKESTATIC,
                capCls, "setShouldReceiveVelocityUpdates", "(Lnet/minecraft/world/entity/EntityType$Builder;Z)Lnet/minecraft/world/entity/EntityType$Builder;",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/EntityType$Builder", "setCustomClientFactory", "(Ljava/util/function/BiFunction;)Lnet/minecraft/world/entity/EntityType$Builder;",
                Opcodes.INVOKESTATIC,
                capCls, "setCustomClientFactory", "(Lnet/minecraft/world/entity/EntityType$Builder;Ljava/util/function/BiFunction;)Lnet/minecraft/world/entity/EntityType$Builder;",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/EntityType$Builder", "setTrackingRange", "(I)Lnet/minecraft/world/entity/EntityType$Builder;",
                Opcodes.INVOKEVIRTUAL,
                "net/minecraft/world/entity/EntityType$Builder", "clientTrackingRange", "(I)Lnet/minecraft/world/entity/EntityType$Builder;",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/EntityType$Builder", "setUpdateInterval", "(I)Lnet/minecraft/world/entity/EntityType$Builder;",
                Opcodes.INVOKEVIRTUAL,
                "net/minecraft/world/entity/EntityType$Builder", "updateInterval", "(I)Lnet/minecraft/world/entity/EntityType$Builder;",
                false
        );
        registerMethod(
                "net/minecraft/world/attribute/AmbientParticle", "getOptions", "()Lnet/minecraft/core/particles/ParticleOptions;",
                Opcodes.INVOKEVIRTUAL,
                "net/minecraft/world/attribute/AmbientParticle", "particle", "()Lnet/minecraft/core/particles/ParticleOptions;",
                false
        );
        registerMethod(
                "net/minecraft/world/attribute/AmbientParticle", "getProbability", "()F",
                Opcodes.INVOKEVIRTUAL,
                "net/minecraft/world/attribute/AmbientParticle", "probability", "()F",
                false
        );
        registerMethod(
                "net/minecraft/world/item/Item$Properties", "component", "(Ljava/util/function/Supplier;Ljava/lang/Object;)Lnet/minecraft/world/item/Item$Properties;",
                Opcodes.INVOKESTATIC,
                capCls, "itemComponent", "(Lnet/minecraft/world/item/Item$Properties;Ljava/util/function/Supplier;Ljava/lang/Object;)Lnet/minecraft/world/item/Item$Properties;",
                false
        );
        for (String compOwner : new String[]{
                "net/minecraft/world/item/ItemStackTemplate",
                "net/minecraft/world/item/ItemStack",
                "net/minecraft/world/item/ItemInstance",
                "net/minecraft/core/component/DataComponentHolder"
        }) {
            registerMethod(
                    compOwner, "getOrDefault", "(Ljava/util/function/Supplier;Ljava/lang/Object;)Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC,
                    capCls, "getOrDefaultComponent", "(Ljava/lang/Object;Ljava/util/function/Supplier;Ljava/lang/Object;)Ljava/lang/Object;",
                    false
            );
        }
        for (String holderOwner : new String[]{
                "net/minecraft/core/Holder",
                "net/minecraft/core/Holder$Reference",
                "net/minecraft/core/Holder$Direct"
        }) {
            registerMethod(
                    holderOwner, "getKey", "()Lnet/minecraft/resources/ResourceKey;",
                    Opcodes.INVOKESTATIC,
                    capCls, "holderKey", "(Lnet/minecraft/core/Holder;)Lnet/minecraft/resources/ResourceKey;",
                    false
            );
        }
        String dcmBuilderCls = "net/minecraft/core/component/DataComponentMap$Builder";
        String dctDesc = "Lnet/minecraft/core/component/DataComponentType;";
        registerMethod(
                dcmBuilderCls, "set", "(Ljava/util/function/Supplier;Ljava/lang/Object;)L" + dcmBuilderCls + ";",
                Opcodes.INVOKESTATIC,
                capCls, "setComponentMapBuilder", "(L" + dcmBuilderCls + ";Ljava/util/function/Supplier;Ljava/lang/Object;)L" + dcmBuilderCls + ";",
                false
        );
        registerMethod(
                dcmBuilderCls, "get", "(Ljava/util/function/Supplier;)Ljava/lang/Object;",
                Opcodes.INVOKESTATIC,
                capCls, "getComponentMapBuilder", "(L" + dcmBuilderCls + ";Ljava/util/function/Supplier;)Ljava/lang/Object;",
                false
        );
        registerMethod(
                dcmBuilderCls, "get", "(" + dctDesc + ")Ljava/lang/Object;",
                Opcodes.INVOKESTATIC,
                capCls, "getComponentMapBuilder", "(L" + dcmBuilderCls + ";" + dctDesc + ")Ljava/lang/Object;",
                false
        );
        registerMethod(
                dcmBuilderCls, "has", "(Ljava/util/function/Supplier;)Z",
                Opcodes.INVOKESTATIC,
                capCls, "hasComponentMapBuilder", "(L" + dcmBuilderCls + ";Ljava/util/function/Supplier;)Z",
                false
        );
        registerMethod(
                dcmBuilderCls, "has", "(" + dctDesc + ")Z",
                Opcodes.INVOKESTATIC,
                capCls, "hasComponentMapBuilder", "(L" + dcmBuilderCls + ";" + dctDesc + ")Z",
                false
        );
        registerMethod(
                dcmBuilderCls, "getOrDefault", "(Ljava/util/function/Supplier;Ljava/lang/Object;)Ljava/lang/Object;",
                Opcodes.INVOKESTATIC,
                capCls, "getComponentMapBuilderOrDefault", "(L" + dcmBuilderCls + ";Ljava/util/function/Supplier;Ljava/lang/Object;)Ljava/lang/Object;",
                false
        );
        registerMethod(
                dcmBuilderCls, "remove", "(Ljava/util/function/Supplier;)L" + dcmBuilderCls + ";",
                Opcodes.INVOKESTATIC,
                capCls, "removeComponentMapBuilder", "(L" + dcmBuilderCls + ";Ljava/util/function/Supplier;)L" + dcmBuilderCls + ";",
                false
        );
        String dcpCls = "net/minecraft/core/component/DataComponentPatch";
        registerMethod(
                dcpCls, "entrySet", "()Ljava/util/Set;",
                Opcodes.INVOKESTATIC,
                capCls, "dataComponentPatchEntrySet", "(L" + dcpCls + ";)Ljava/util/Set;",
                false
        );
        registerMethod(
                dcpCls, "get", "(" + dctDesc + ")Ljava/util/Optional;",
                Opcodes.INVOKESTATIC,
                capCls, "dataComponentPatchGet", "(L" + dcpCls + ";" + dctDesc + ")Ljava/util/Optional;",
                false
        );
        registerMethod(
                dcpCls, "getPatch", "(" + dctDesc + ")Ljava/util/Optional;",
                Opcodes.INVOKESTATIC,
                capCls, "dataComponentPatchGet", "(L" + dcpCls + ";" + dctDesc + ")Ljava/util/Optional;",
                false
        );
        registerField(
                "net/minecraft/core/component/DataComponents", "HIDE_ADDITIONAL_TOOLTIP", dctDesc,
                capCls, "LEGACY_HIDE_ADDITIONAL_TOOLTIP", dctDesc
        );
        registerField(
                "net/minecraft/core/component/DataComponents", "MAP_COLOR", dctDesc,
                capCls, "LEGACY_MAP_COLOR", dctDesc
        );
        String dcpBuilderCls = "net/minecraft/core/component/DataComponentPatch$Builder";
        registerMethod(
                dcpBuilderCls, "set", "(Ljava/util/function/Supplier;Ljava/lang/Object;)L" + dcpBuilderCls + ";",
                Opcodes.INVOKESTATIC,
                capCls, "setComponentPatchBuilder", "(L" + dcpBuilderCls + ";Ljava/util/function/Supplier;Ljava/lang/Object;)L" + dcpBuilderCls + ";",
                false
        );
        String p1Desc = "(Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;)Lcom/mojang/datafixers/Products$P1;";
        for (String lmOwner : new String[]{
                "net/neoforged/neoforge/common/loot/LootModifier",
                "net/minecraftforge/common/loot/LootModifier",
                capCls + "$LootModifier"
        }) {
            registerMethod(lmOwner, "codecStart", p1Desc, Opcodes.INVOKESTATIC, capCls + "$LootModifier", "codecStartLegacy", p1Desc, false);
        }
        String ctbCls = "net/minecraft/world/item/CreativeModeTab$Builder";
        String ctbRet = "Lnet/minecraft/world/item/CreativeModeTab$Builder;";
        for (String m : new String[]{"hideTitle", "noScrollBar", "alignedRight", "withSearchBar"}) {
            registerMethod(ctbCls, m, "()" + ctbRet, Opcodes.INVOKESTATIC, capCls, "tabBuilderIdentity", "(" + ctbRet + ")" + ctbRet, false);
        }
        for (String m : new String[]{"withSearchBar", "withSlotColor", "withLabelColor"}) {
            registerMethod(ctbCls, m, "(I)" + ctbRet, Opcodes.INVOKESTATIC, capCls, "tabBuilderIdentity", "(" + ctbRet + "I)" + ctbRet, false);
        }
        String ctbObjTargetDesc = "(" + ctbRet + "Ljava/lang/Object;)" + ctbRet;
        for (String orderMethod : new String[]{"withTabsBefore", "withTabsAfter"}) {
            for (String argDesc : new String[]{
                    "[Lnet/minecraft/resources/ResourceKey;",
                    "[Lnet/minecraft/resources/Identifier;",
                    "[Lnet/minecraft/world/item/CreativeModeTab;",
                    "[Ljava/lang/Object;"
            }) {
                registerMethod(ctbCls, orderMethod, "(" + argDesc + ")" + ctbRet, Opcodes.INVOKESTATIC, capCls, "tabBuilderIdentity", ctbObjTargetDesc, false);
            }
        }
        registerMethod(ctbCls, "withTabFactory", "(Ljava/util/function/Function;)" + ctbRet, Opcodes.INVOKESTATIC, capCls, "tabBuilderIdentity", ctbObjTargetDesc, false);
        registerMethod(ctbCls, "withBackgroundLocation", "(" + identifierDesc + ")" + ctbRet, Opcodes.INVOKESTATIC, capCls, "tabBuilderIdentity", ctbObjTargetDesc, false);
        registerMethod(
                "net/fabricmc/fabric/api/event/registry/FabricRegistryBuilder", "createSimple",
                "(Ljava/lang/Class;" + identifierDesc + ")Lnet/fabricmc/fabric/api/event/registry/FabricRegistryBuilder;",
                Opcodes.INVOKESTATIC,
                "net/fabricmc/fabric/api/event/registry/FabricRegistryBuilder", "create",
                "(Ljava/lang/Class;" + identifierDesc + ")Lnet/fabricmc/fabric/api/event/registry/FabricRegistryBuilder;",
                false
        );
        registerMethod(
                "net/fabricmc/fabric/api/event/registry/FabricRegistryBuilder", "createSimple",
                "(Lnet/minecraft/resources/ResourceKey;)Lnet/fabricmc/fabric/api/event/registry/FabricRegistryBuilder;",
                Opcodes.INVOKESTATIC,
                "net/fabricmc/fabric/api/event/registry/FabricRegistryBuilder", "create",
                "(Lnet/minecraft/resources/ResourceKey;)Lnet/fabricmc/fabric/api/event/registry/FabricRegistryBuilder;",
                false
        );

        // NeoForge extensible enum safe valueOf redirects
        String fapiBridge = "io/github/mcbridge/shim/fabric/LegacyFabricApiBridge";
        registerMethod(
                "net/minecraft/world/item/Rarity", "valueOf", "(Ljava/lang/String;)Lnet/minecraft/world/item/Rarity;",
                Opcodes.INVOKESTATIC,
                fapiBridge, "safeRarityValueOf", "(Ljava/lang/String;)Lnet/minecraft/world/item/Rarity;",
                false
        );
        registerMethod(
                "net/minecraft/world/item/ItemDisplayContext", "valueOf", "(Ljava/lang/String;)Lnet/minecraft/world/item/ItemDisplayContext;",
                Opcodes.INVOKESTATIC,
                fapiBridge, "safeDisplayContextValueOf", "(Ljava/lang/String;)Lnet/minecraft/world/item/ItemDisplayContext;",
                false
        );
        registerMethod(
                "net/minecraft/world/damagesource/DamageEffects", "valueOf", "(Ljava/lang/String;)Lnet/minecraft/world/damagesource/DamageEffects;",
                Opcodes.INVOKESTATIC,
                fapiBridge, "safeDamageEffectsValueOf", "(Ljava/lang/String;)Lnet/minecraft/world/damagesource/DamageEffects;",
                false
        );
        registerMethod(
                "net/minecraft/world/level/biome/BiomeSpecialEffects$GrassColorModifier", "valueOf",
                "(Ljava/lang/String;)Lnet/minecraft/world/level/biome/BiomeSpecialEffects$GrassColorModifier;",
                Opcodes.INVOKESTATIC,
                fapiBridge, "safeGrassColorModifierValueOf",
                "(Ljava/lang/String;)Lnet/minecraft/world/level/biome/BiomeSpecialEffects$GrassColorModifier;",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/MobCategory", "valueOf",
                "(Ljava/lang/String;)Lnet/minecraft/world/entity/MobCategory;",
                Opcodes.INVOKESTATIC,
                fapiBridge, "safeMobCategoryValueOf",
                "(Ljava/lang/String;)Lnet/minecraft/world/entity/MobCategory;",
                false
        );
        registerMethod(
                "net/minecraft/client/model/HumanoidModel$ArmPose", "valueOf",
                "(Ljava/lang/String;)Lnet/minecraft/client/model/HumanoidModel$ArmPose;",
                Opcodes.INVOKESTATIC,
                fapiBridge, "safeArmPoseValueOf",
                "(Ljava/lang/String;)Lnet/minecraft/client/model/HumanoidModel$ArmPose;",
                false
        );
        registerMethod(
                "net/magister/liberanimalium/platform/neoforge/NeoForgeArmPoses", "bind",
                "(Ljava/lang/String;ZLnet/magister/liberanimalium/platform/client/ArmPoses$Transform;)Lnet/minecraft/client/model/HumanoidModel$ArmPose;",
                Opcodes.INVOKESTATIC,
                fapiBridge, "bindArmPose",
                "(Ljava/lang/String;ZLjava/lang/Object;)Lnet/minecraft/client/model/HumanoidModel$ArmPose;",
                false
        );
        String flammCls = "net/fabricmc/fabric/api/registry/FlammableBlockRegistry";
        String flammDesc = "Lnet/fabricmc/fabric/api/registry/FlammableBlockRegistry;";
        registerMethod(
                flammCls, "getDefaultInstance",
                "()" + flammDesc,
                Opcodes.INVOKESTATIC,
                fapiBridge, "safeFlammableDefaultInstance",
                "()" + flammDesc,
                false
        );
        registerMethod(
                flammCls, "getInstance",
                "(Lnet/minecraft/world/level/block/Block;)" + flammDesc,
                Opcodes.INVOKESTATIC,
                fapiBridge, "safeFlammableInstance",
                "(Lnet/minecraft/world/level/block/Block;)" + flammDesc,
                false
        );
    }

    private void registerVanilla1165To263ClassMoves() {
        // Pre-1.21.11 / Pre-26.2 ResourceLocation & RenderPipeline nested moves
        registerClass("net/minecraft/resources/ResourceLocation", "net/minecraft/resources/Identifier");
        registerClass("net/minecraft/util/ResourceLocation", "net/minecraft/resources/Identifier");
        registerClass("com/mojang/blaze3d/pipeline/RenderPipeline$UniformDescription", "com/mojang/renderpearl/api/pipeline/BindGroupLayout$UniformDescription");

        // 1.21.11 -> 26.2 CriteriaTriggers & predicates split (covers both critereon and criterion)
        registerClass("net/minecraft/advancements/CriteriaTriggers", "net/minecraft/advancements/triggers/CriteriaTriggers");
        registerClass("net/minecraft/advancements/Criterion", "net/minecraft/advancements/triggers/Criterion");
        registerClass("net/minecraft/advancements/CriterionTrigger", "net/minecraft/advancements/triggers/CriterionTrigger");
        for (String oldPkg : new String[]{"net/minecraft/advancements/criterion/", "net/minecraft/advancements/critereon/"}) {
            for (String pred : new String[]{
                    "BlockPredicate", "BlockPredicate$Builder",
                    "DamagePredicate", "DamagePredicate$Builder",
                    "DamageSourcePredicate", "DamageSourcePredicate$Builder",
                    "DistancePredicate",
                    "EnchantmentPredicate",
                    "FluidPredicate", "FluidPredicate$Builder",
                    "ItemPredicate", "ItemPredicate$Builder",
                    "LightPredicate", "LightPredicate$Builder",
                    "LocationPredicate", "LocationPredicate$Builder", "LocationPredicate$PositionPredicate",
                    "MinMaxBounds", "MinMaxBounds$Bounds", "MinMaxBounds$Doubles", "MinMaxBounds$FloatDegrees", "MinMaxBounds$Ints",
                    "MobEffectsPredicate", "MobEffectsPredicate$Builder", "MobEffectsPredicate$MobEffectInstancePredicate",
                    "NbtPredicate",
                    "StatePropertiesPredicate", "StatePropertiesPredicate$Builder",
                    "TagPredicate"
            }) {
                registerClass(oldPkg + pred, "net/minecraft/advancements/predicates/" + pred);
            }
            for (String entPred : new String[]{
                    "EntityEquipmentPredicate", "EntityEquipmentPredicate$Builder",
                    "EntityFlagsPredicate", "EntityFlagsPredicate$Builder",
                    "EntityPredicate", "EntityPredicate$Builder",
                    "EntitySubPredicate", "EntitySubPredicates",
                    "EntityTypePredicate",
                    "FishingHookPredicate",
                    "LightningBoltPredicate",
                    "MovementPredicate",
                    "PlayerPredicate", "PlayerPredicate$Builder"
            }) {
                registerClass(oldPkg + entPred, "net/minecraft/advancements/predicates/entity/" + entPred);
            }
        }
        registerClass("net/minecraft/world/level/biome/AmbientParticleSettings", "net/minecraft/world/attribute/AmbientParticle");

        // Common 1.16.5 Forge MCP -> 26.3 Mojmap class moves
        registerClass("net/minecraft/util/math/BlockPos", "net/minecraft/core/BlockPos");
        registerClass("net/minecraft/util/math/BlockPos$Mutable", "net/minecraft/core/BlockPos$MutableBlockPos");
        registerClass("net/minecraft/util/math/vector/Vector3d", "net/minecraft/world/phys/Vec3");
        registerClass("net/minecraft/util/math/Vec3d", "net/minecraft/world/phys/Vec3");
        registerClass("net/minecraft/util/Direction", "net/minecraft/core/Direction");
        registerClass("net/minecraft/world/World", "net/minecraft/world/level/Level");
        registerClass("net/minecraft/world/IWorld", "net/minecraft/world/level/LevelAccessor");
        registerClass("net/minecraft/entity/Entity", "net/minecraft/world/entity/Entity");
        registerClass("net/minecraft/entity/LivingEntity", "net/minecraft/world/entity/LivingEntity");
        registerClass("net/minecraft/entity/player/PlayerEntity", "net/minecraft/world/entity/player/Player");
        registerClass("net/minecraft/item/Item", "net/minecraft/world/item/Item");
        registerClass("net/minecraft/item/Item$Properties", "net/minecraft/world/item/Item$Properties");
        registerClass("net/minecraft/item/ItemStack", "net/minecraft/world/item/ItemStack");
        registerClass("net/minecraft/block/Block", "net/minecraft/world/level/block/Block");
        registerClass("net/minecraft/block/BlockState", "net/minecraft/world/level/block/state/BlockState");
        registerClass("net/minecraft/util/text/ITextComponent", "net/minecraft/network/chat/Component");
        registerClass("net/minecraft/util/ActionResultType", "net/minecraft/world/InteractionResult");
        registerClass("net/minecraft/util/Hand", "net/minecraft/world/InteractionHand");
    }

    private void registerForgeAndNeoForgeBridges() {
        String forgePkg = "io/github/mcbridge/shim/forge/";
        registerClass("net/minecraftforge/eventbus/api/IEventBus", forgePkg + "LegacyEventBusBridge");
        registerClass("net/neoforged/bus/api/IEventBus", forgePkg + "LegacyEventBusBridge");
        registerClass("net/minecraftforge/eventbus/api/SubscribeEvent", forgePkg + "LegacySubscribeEvent");
        registerClass("net/neoforged/bus/api/SubscribeEvent", forgePkg + "LegacySubscribeEvent");

        registerClass("net/minecraftforge/fml/javafmlmod/FMLJavaModLoadingContext", forgePkg + "LegacyFmlModLoadingContext");
        registerClass("net/minecraftforge/fml/ModLoadingContext", forgePkg + "LegacyFmlModLoadingContext");
        registerClass("net/neoforged/fml/ModLoadingContext", forgePkg + "LegacyFmlModLoadingContext");

        registerClass("net/minecraftforge/fml/ModContainer", forgePkg + "LegacyModContainerBridge");
        registerClass("net/neoforged/fml/ModContainer", forgePkg + "LegacyModContainerBridge");

        registerClass("net/minecraftforge/api/distmarker/Dist", forgePkg + "LegacyDistBridge");
        registerClass("net/neoforged/api/distmarker/Dist", forgePkg + "LegacyDistBridge");

        registerClass("net/minecraftforge/common/MinecraftForge", forgePkg + "LegacyFmlModLoadingContext$GlobalHooks");
        registerClass("net/neoforged/neoforge/common/NeoForge", forgePkg + "LegacyFmlModLoadingContext$GlobalHooks");

        registerClass("net/minecraftforge/fml/loading/FMLEnvironment", forgePkg + "LegacyFmlModLoadingContext$FmlEnv");
        registerClass("net/neoforged/fml/loading/FMLEnvironment", forgePkg + "LegacyFmlModLoadingContext$FmlEnv");
        registerClass("net/minecraftforge/fml/loading/FMLLoader", forgePkg + "LegacyFmlModLoadingContext$FmlEnv");
        registerClass("net/neoforged/fml/loading/FMLLoader", forgePkg + "LegacyFmlModLoadingContext$FmlEnv");

        registerClass("net/minecraftforge/fml/ModList", forgePkg + "LegacyFmlModLoadingContext$ModListBridge");
        registerClass("net/neoforged/fml/ModList", forgePkg + "LegacyFmlModLoadingContext$ModListBridge");

        // DeferredRegister & Holders (NeoForge + Forge 1.16.5-1.21+)
        registerClass("net/neoforged/neoforge/registries/DeferredRegister", forgePkg + "LegacyDeferredRegisterBridge$DeferredRegister");
        registerClass("net/neoforged/neoforge/registries/DeferredRegister$Blocks", forgePkg + "LegacyDeferredRegisterBridge$DeferredRegister$Blocks");
        registerClass("net/neoforged/neoforge/registries/DeferredRegister$Items", forgePkg + "LegacyDeferredRegisterBridge$DeferredRegister$Items");
        registerClass("net/neoforged/neoforge/registries/DeferredRegister$DataComponents", forgePkg + "LegacyDeferredRegisterBridge$DeferredRegister$DataComponents");
        registerClass("net/neoforged/neoforge/registries/DeferredRegister$Entities", forgePkg + "LegacyDeferredRegisterBridge$DeferredRegister$Entities");
        registerClass("net/neoforged/neoforge/registries/DeferredHolder", forgePkg + "LegacyDeferredRegisterBridge$DeferredHolder");
        registerClass("net/neoforged/neoforge/registries/DeferredBlock", forgePkg + "LegacyDeferredRegisterBridge$DeferredBlock");
        registerClass("net/neoforged/neoforge/registries/DeferredItem", forgePkg + "LegacyDeferredRegisterBridge$DeferredItem");
        registerClass("net/minecraftforge/registries/DeferredRegister", forgePkg + "LegacyDeferredRegisterBridge$DeferredRegister");
        registerClass("net/minecraftforge/registries/RegistryObject", forgePkg + "LegacyDeferredRegisterBridge$DeferredHolder");

        // Config Specs & Config Events (NeoForge + Forge)
        registerClass("net/neoforged/fml/config/IConfigSpec", forgePkg + "LegacyConfigBridge$IConfigSpec");
        registerClass("net/minecraftforge/fml/config/IConfigSpec", forgePkg + "LegacyConfigBridge$IConfigSpec");
        registerClass("net/neoforged/fml/config/ModConfig", forgePkg + "LegacyConfigBridge$ModConfig");
        registerClass("net/minecraftforge/fml/config/ModConfig", forgePkg + "LegacyConfigBridge$ModConfig");
        registerClass("net/neoforged/fml/config/ModConfig$Type", forgePkg + "LegacyConfigBridge$ModConfigType");
        registerClass("net/minecraftforge/fml/config/ModConfig$Type", forgePkg + "LegacyConfigBridge$ModConfigType");
        registerClass("net/neoforged/fml/event/config/ModConfigEvent", forgePkg + "LegacyConfigBridge$ModConfigEvent");
        registerClass("net/neoforged/fml/event/config/ModConfigEvent$Loading", forgePkg + "LegacyConfigBridge$ModConfigEvent$Loading");
        registerClass("net/neoforged/fml/event/config/ModConfigEvent$Reloading", forgePkg + "LegacyConfigBridge$ModConfigEvent$Reloading");
        registerClass("net/neoforged/fml/event/config/ModConfigEvent$Unloading", forgePkg + "LegacyConfigBridge$ModConfigEvent$Unloading");
        registerClass("net/minecraftforge/fml/event/config/ModConfigEvent", forgePkg + "LegacyConfigBridge$ModConfigEvent");
        registerClass("net/minecraftforge/fml/event/config/ModConfigEvent$Loading", forgePkg + "LegacyConfigBridge$ModConfigEvent$Loading");
        registerClass("net/minecraftforge/fml/event/config/ModConfigEvent$Reloading", forgePkg + "LegacyConfigBridge$ModConfigEvent$Reloading");

        registerClass("net/neoforged/neoforge/common/ModConfigSpec", forgePkg + "LegacyConfigBridge$ModConfigSpec");
        registerClass("net/neoforged/neoforge/common/ModConfigSpec$Builder", forgePkg + "LegacyConfigBridge$ModConfigSpec$Builder");
        registerClass("net/neoforged/neoforge/common/ModConfigSpec$ConfigValue", forgePkg + "LegacyConfigBridge$ModConfigSpec$ConfigValue");
        registerClass("net/neoforged/neoforge/common/ModConfigSpec$BooleanValue", forgePkg + "LegacyConfigBridge$ModConfigSpec$BooleanValue");
        registerClass("net/neoforged/neoforge/common/ModConfigSpec$IntValue", forgePkg + "LegacyConfigBridge$ModConfigSpec$IntValue");
        registerClass("net/neoforged/neoforge/common/ModConfigSpec$DoubleValue", forgePkg + "LegacyConfigBridge$ModConfigSpec$DoubleValue");
        registerClass("net/neoforged/neoforge/common/ModConfigSpec$LongValue", forgePkg + "LegacyConfigBridge$ModConfigSpec$LongValue");
        registerClass("net/neoforged/neoforge/common/ModConfigSpec$EnumValue", forgePkg + "LegacyConfigBridge$ModConfigSpec$EnumValue");

        registerClass("net/minecraftforge/common/ForgeConfigSpec", forgePkg + "LegacyConfigBridge$ModConfigSpec");
        registerClass("net/minecraftforge/common/ForgeConfigSpec$Builder", forgePkg + "LegacyConfigBridge$ModConfigSpec$Builder");
        registerClass("net/minecraftforge/common/ForgeConfigSpec$ConfigValue", forgePkg + "LegacyConfigBridge$ModConfigSpec$ConfigValue");
        registerClass("net/minecraftforge/common/ForgeConfigSpec$BooleanValue", forgePkg + "LegacyConfigBridge$ModConfigSpec$BooleanValue");
        registerClass("net/minecraftforge/common/ForgeConfigSpec$IntValue", forgePkg + "LegacyConfigBridge$ModConfigSpec$IntValue");
        registerClass("net/minecraftforge/common/ForgeConfigSpec$DoubleValue", forgePkg + "LegacyConfigBridge$ModConfigSpec$DoubleValue");
        registerClass("net/minecraftforge/common/ForgeConfigSpec$LongValue", forgePkg + "LegacyConfigBridge$ModConfigSpec$LongValue");
        registerClass("net/minecraftforge/common/ForgeConfigSpec$EnumValue", forgePkg + "LegacyConfigBridge$ModConfigSpec$EnumValue");

        // Extension Points & Lifecycle Events
        registerClass("net/neoforged/fml/IExtensionPoint", forgePkg + "LegacyLifecycleEventsBridge$IExtensionPoint");
        registerClass("net/minecraftforge/fml/IExtensionPoint", forgePkg + "LegacyLifecycleEventsBridge$IExtensionPoint");
        registerClass("net/minecraftforge/fml/IExtensionPoint$DisplayTest", forgePkg + "LegacyLifecycleEventsBridge$IExtensionPoint$DisplayTest");
        registerClass("net/neoforged/fml/event/IModBusEvent", forgePkg + "LegacyLifecycleEventsBridge$IModBusEvent");
        registerClass("net/minecraftforge/fml/event/IModBusEvent", forgePkg + "LegacyLifecycleEventsBridge$IModBusEvent");
        registerClass("net/neoforged/fml/event/lifecycle/ParallelDispatchEvent", forgePkg + "LegacyLifecycleEventsBridge$ParallelDispatchEvent");
        registerClass("net/minecraftforge/fml/event/lifecycle/ParallelDispatchEvent", forgePkg + "LegacyLifecycleEventsBridge$ParallelDispatchEvent");
        registerClass("net/neoforged/fml/event/lifecycle/FMLCommonSetupEvent", forgePkg + "LegacyLifecycleEventsBridge$FMLCommonSetupEvent");
        registerClass("net/minecraftforge/fml/event/lifecycle/FMLCommonSetupEvent", forgePkg + "LegacyLifecycleEventsBridge$FMLCommonSetupEvent");
        registerClass("net/neoforged/fml/event/lifecycle/FMLClientSetupEvent", forgePkg + "LegacyLifecycleEventsBridge$FMLClientSetupEvent");
        registerClass("net/minecraftforge/fml/event/lifecycle/FMLClientSetupEvent", forgePkg + "LegacyLifecycleEventsBridge$FMLClientSetupEvent");
        registerClass("net/neoforged/fml/event/lifecycle/FMLDedicatedServerSetupEvent", forgePkg + "LegacyLifecycleEventsBridge$FMLDedicatedServerSetupEvent");
        registerClass("net/minecraftforge/fml/event/lifecycle/FMLDedicatedServerSetupEvent", forgePkg + "LegacyLifecycleEventsBridge$FMLDedicatedServerSetupEvent");
        registerClass("net/neoforged/fml/event/lifecycle/InterModEnqueueEvent", forgePkg + "LegacyLifecycleEventsBridge$InterModEnqueueEvent");
        registerClass("net/minecraftforge/fml/event/lifecycle/InterModEnqueueEvent", forgePkg + "LegacyLifecycleEventsBridge$InterModEnqueueEvent");
        registerClass("net/neoforged/fml/event/lifecycle/InterModProcessEvent", forgePkg + "LegacyLifecycleEventsBridge$InterModProcessEvent");
        registerClass("net/minecraftforge/fml/event/lifecycle/InterModProcessEvent", forgePkg + "LegacyLifecycleEventsBridge$InterModProcessEvent");
        registerClass("net/neoforged/fml/event/lifecycle/FMLLoadCompleteEvent", forgePkg + "LegacyLifecycleEventsBridge$FMLLoadCompleteEvent");
        registerClass("net/minecraftforge/fml/event/lifecycle/FMLLoadCompleteEvent", forgePkg + "LegacyLifecycleEventsBridge$FMLLoadCompleteEvent");

        // Networking, Hooks & ServerLifecycleHooks
        registerClass("net/neoforged/neoforge/network/PacketDistributor", forgePkg + "LegacyNetworkAndHooksBridge$PacketDistributor");
        registerClass("net/neoforged/neoforge/client/network/ClientPacketDistributor", forgePkg + "LegacyNetworkAndHooksBridge$ClientPacketDistributor");
        registerClass("net/neoforged/neoforge/network/handling/IPayloadContext", forgePkg + "LegacyNetworkAndHooksBridge$IPayloadContext");
        registerClass("net/neoforged/neoforge/event/EventHooks", forgePkg + "LegacyNetworkAndHooksBridge$EventHooks");
        registerClass("net/minecraftforge/event/ForgeEventFactory", forgePkg + "LegacyNetworkAndHooksBridge$EventHooks");
        registerClass("net/neoforged/neoforge/server/ServerLifecycleHooks", forgePkg + "LegacyNetworkAndHooksBridge$ServerLifecycleHooks");
        registerClass("net/minecraftforge/server/ServerLifecycleHooks", forgePkg + "LegacyNetworkAndHooksBridge$ServerLifecycleHooks");
        registerClass("net/minecraftforge/fml/server/ServerLifecycleHooks", forgePkg + "LegacyNetworkAndHooksBridge$ServerLifecycleHooks");
    }

    private void registerVanilla263ExtendedMoves() {
        registerClass("net/minecraft/Util", "net/minecraft/util/Util");
        registerClass("net/minecraft/client/renderer/RenderType", "net/minecraft/client/renderer/rendertype/RenderType");
        registerClass("net/minecraft/client/model/PlayerModel", "net/minecraft/client/model/player/PlayerModel");
        registerClass("net/minecraft/client/model/VillagerModel", "net/minecraft/client/model/npc/VillagerModel");
        registerClass("net/minecraft/client/resources/PlayerSkin", "net/minecraft/world/entity/player/PlayerSkin");
        registerClass("net/minecraft/client/player/Input", "net/minecraft/world/entity/player/Input");
        registerClass("net/minecraft/world/entity/MobSpawnType", "net/minecraft/world/entity/EntitySpawnReason");
        registerClass("net/minecraft/world/item/UseAnim", "net/minecraft/world/item/ItemUseAnimation");
        registerClass("net/minecraft/world/level/GameRules", "net/minecraft/world/level/gamerules/GameRules");
        registerClass("net/minecraft/world/level/GameRules$Key", "net/minecraft/world/level/gamerules/GameRule");
        registerClass("net/minecraft/world/level/GameRules$Category", "net/minecraft/world/level/gamerules/GameRuleCategory");
        registerClass("net/minecraft/client/gui/components/toasts/ToastComponent", "net/minecraft/client/gui/components/toasts/ToastManager");
        registerClass("net/minecraft/client/renderer/entity/layers/SheepFurLayer", "net/minecraft/client/renderer/entity/layers/SheepWoolLayer");
        registerClass("net/minecraft/client/resources/model/BlockModelRotation", "net/minecraft/client/renderer/block/dispatch/BlockModelRotation");
        registerClass("net/minecraft/world/entity/SpawnPlacements$Type", "net/minecraft/world/entity/SpawnPlacementType");
        registerClass("net/minecraft/world/level/block/FarmBlock", "net/minecraft/world/level/block/FarmlandBlock");
        registerClass("net/minecraft/world/level/block/SnowyDirtBlock", "net/minecraft/world/level/block/SnowyBlock");
        registerClass("net/minecraft/world/level/block/WaterlilyBlock", "net/minecraft/world/level/block/LilyPadBlock");
        registerClass("net/minecraft/world/entity/animal/Parrot", "net/minecraft/world/entity/animal/parrot/Parrot");
        registerClass("net/minecraft/world/entity/animal/Sheep", "net/minecraft/world/entity/animal/sheep/Sheep");
        registerClass("net/minecraft/world/entity/animal/horse/AbstractHorse", "net/minecraft/world/entity/animal/equine/AbstractHorse");
        registerClass("net/minecraft/world/entity/monster/Spider", "net/minecraft/world/entity/monster/spider/Spider");
        registerClass("net/minecraft/world/entity/monster/Zombie", "net/minecraft/world/entity/monster/zombie/Zombie");
        registerClass("net/minecraft/world/entity/projectile/Fireball", "net/minecraft/world/entity/projectile/hurtingprojectile/Fireball");
        registerClass("net/minecraft/world/entity/projectile/LargeFireball", "net/minecraft/world/entity/projectile/hurtingprojectile/LargeFireball");
        registerClass("net/minecraft/world/entity/projectile/WitherSkull", "net/minecraft/world/entity/projectile/hurtingprojectile/WitherSkull");
        registerClass("net/minecraft/world/item/armortrim/TrimMaterial", "net/minecraft/world/item/equipment/trim/TrimMaterial");
        registerClass("net/minecraft/world/entity/decoration/PaintingVariant", "net/minecraft/world/entity/decoration/painting/PaintingVariant");
        registerClass("net/minecraft/client/model/PigModel", "net/minecraft/client/model/animal/pig/PigModel");
        registerClass("net/minecraft/client/model/PiglinHeadModel", "net/minecraft/client/model/object/skull/PiglinHeadModel");
        registerClass("net/minecraft/client/model/SilverfishModel", "net/minecraft/client/model/monster/silverfish/SilverfishModel");
        registerClass("net/minecraft/client/model/SkeletonModel", "net/minecraft/client/model/monster/skeleton/SkeletonModel");
        registerClass("net/minecraft/client/model/SkullModel", "net/minecraft/client/model/object/skull/SkullModel");
        registerClass("net/minecraft/client/model/SkullModelBase", "net/minecraft/client/model/object/skull/SkullModelBase");
        registerClass("net/minecraft/client/model/SlimeModel", "net/minecraft/client/model/monster/slime/SlimeModel");
        registerClass("net/minecraft/client/model/WolfModel", "net/minecraft/client/model/animal/wolf/WolfModel");
        registerClass("net/minecraft/client/model/SheepModel", "net/minecraft/client/model/animal/sheep/SheepModel");
        registerClass("net/minecraft/client/model/SheepFurModel", "net/minecraft/client/model/animal/sheep/SheepFurModel");
        registerClass("net/minecraft/client/model/SpiderModel", "net/minecraft/client/model/monster/spider/SpiderModel");
        registerClass("net/minecraft/client/model/ZombieModel", "net/minecraft/client/model/monster/zombie/ZombieModel");
        registerClass("net/minecraft/client/model/BoatModel", "net/minecraft/client/model/object/boat/BoatModel");
        registerClass("net/minecraft/client/model/ChestBoatModel", "net/minecraft/client/model/object/boat/BoatModel");
        registerClass("net/minecraft/client/renderer/blockentity/SignRenderer", "net/minecraft/client/renderer/blockentity/StandingSignRenderer");
        registerClass("net/minecraft/server/packs/metadata/MetadataSectionSerializer", "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyMetadataSectionSerializer");
        registerClass("net/minecraft/world/level/levelgen/structure/placement/StructurePlacement$ExclusionZone", "net/minecraft/world/level/levelgen/structure/placement/AbstractSpreadingStructurePlacement$ExclusionZone");
        registerClass("net/minecraft/world/level/levelgen/structure/placement/StructurePlacement$FrequencyReductionMethod", "net/minecraft/world/level/levelgen/structure/placement/AbstractSpreadingStructurePlacement$FrequencyReductionMethod");
        registerClass("net/minecraft/world/level/levelgen/structure/placement/StructurePlacementType", "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyStructurePlacementType");
        registerClass("net/minecraft/world/level/storage/loot/LootDataResolver", "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LootDataResolver");
        registerClass("net/minecraft/data/advancements/AdvancementSubProvider", "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge$AdvancementSubProviderShim");
        registerClass("net/minecraft/world/item/ArmorMaterial", "net/minecraft/world/item/equipment/ArmorMaterial");
        registerClass("net/minecraft/world/item/ArmorMaterials", "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacyArmorMaterials");
        registerClass("net/minecraft/advancements/RequirementsStrategy", "net/minecraft/advancements/AdvancementRequirements$Strategy");
        registerClass("com/mojang/authlib/HttpAuthenticationService", "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$HttpAuthenticationServiceShim");
        registerClass("com/mojang/authlib/exceptions/UserMigratedException", "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$UserMigratedExceptionShim");
        registerClass("com/mojang/authlib/yggdrasil/YggdrasilAuthenticationService", "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$YggdrasilAuthenticationServiceShim");
        registerClass("com/mojang/authlib/yggdrasil/YggdrasilEnvironment", "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$YggdrasilEnvironmentShim");
        registerClass("com/mojang/authlib/yggdrasil/response/MinecraftProfilePropertiesResponse", "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$MinecraftProfilePropertiesResponseShim");
        registerClass("net/minecraft/world/item/armortrim/TrimMaterials", "net/minecraft/world/item/equipment/trim/TrimMaterials");
        registerClass("net/minecraft/world/ContainerListener", "net/minecraft/world/inventory/ContainerListener");
        registerClass("net/minecraft/world/level/biome/AmbientMoodSettings", "net/minecraft/world/attribute/AmbientMoodSettings");
        registerClass("net/minecraft/world/level/BlockAndTintGetter", "net/minecraft/client/renderer/block/BlockAndTintGetter");
        registerClass("net/minecraft/world/level/storage/DimensionDataStorage", "net/minecraft/world/level/storage/SavedDataStorage");
        registerClass("net/minecraft/world/level/block/state/properties/DirectionProperty", "net/minecraft/world/level/block/state/properties/EnumProperty");
        registerClass("com/mojang/blaze3d/platform/GlStateManager", "com/mojang/renderpearl/backend/opengl/GlStateManager");
        registerClass("com/mojang/blaze3d/shaders/Uniform", "com/mojang/renderpearl/backend/opengl/Uniform");

        // 26.x Entity subpackage reorganizations
        registerClass("net/minecraft/world/entity/projectile/AbstractArrow", "net/minecraft/world/entity/projectile/arrow/AbstractArrow");
        registerClass("net/minecraft/world/entity/projectile/AbstractArrow$Pickup", "net/minecraft/world/entity/projectile/arrow/AbstractArrow$Pickup");
        registerClass("net/minecraft/world/entity/projectile/Arrow", "net/minecraft/world/entity/projectile/arrow/Arrow");
        registerClass("net/minecraft/world/entity/projectile/ThrownTrident", "net/minecraft/world/entity/projectile/arrow/ThrownTrident");
        registerClass("net/minecraft/world/entity/projectile/ThrowableItemProjectile", "net/minecraft/world/entity/projectile/throwableitemprojectile/ThrowableItemProjectile");
        registerClass("net/minecraft/world/entity/projectile/ThrownPotion", "net/minecraft/world/entity/projectile/throwableitemprojectile/ThrownSplashPotion");
        registerClass("net/minecraft/world/entity/projectile/AbstractHurtingProjectile", "net/minecraft/world/entity/projectile/hurtingprojectile/AbstractHurtingProjectile");
        registerClass("net/minecraft/world/entity/npc/Villager", "net/minecraft/world/entity/npc/villager/Villager");
        registerClass("net/minecraft/world/entity/npc/VillagerType", "net/minecraft/world/entity/npc/villager/VillagerType");
        registerClass("net/minecraft/world/entity/npc/VillagerProfession", "net/minecraft/world/entity/npc/villager/VillagerProfession");
        registerClass("net/minecraft/world/entity/npc/AbstractVillager", "net/minecraft/world/entity/npc/villager/AbstractVillager");
        registerClass("net/minecraft/world/entity/npc/WanderingTrader", "net/minecraft/world/entity/npc/wanderingtrader/WanderingTrader");
        registerClass("net/minecraft/world/entity/npc/VillagerTrades", "net/minecraft/world/item/trading/VillagerTrades");
        registerClass("net/minecraft/world/entity/animal/Wolf", "net/minecraft/world/entity/animal/wolf/Wolf");
        registerClass("net/minecraft/world/entity/monster/Slime", "net/minecraft/world/entity/monster/cubemob/Slime");
        registerClass("net/minecraft/world/entity/monster/AbstractSkeleton", "net/minecraft/world/entity/monster/skeleton/AbstractSkeleton");
        registerClass("net/minecraft/world/entity/monster/Skeleton", "net/minecraft/world/entity/monster/skeleton/Skeleton");
        registerClass("net/minecraft/world/entity/monster/Stray", "net/minecraft/world/entity/monster/skeleton/Stray");
        registerClass("net/minecraft/world/entity/decoration/Painting", "net/minecraft/world/entity/decoration/painting/Painting");
        registerClass("net/minecraft/world/entity/vehicle/Boat", "net/minecraft/world/entity/vehicle/boat/Boat");
        registerClass("net/minecraft/world/entity/vehicle/Minecart", "net/minecraft/world/entity/vehicle/minecart/Minecart");

        // Loot number providers moved under floats/
        String numPkg = "net/minecraft/world/level/storage/loot/providers/number/";
        registerClass(numPkg + "ConstantValue", numPkg + "floats/ConstantValue");
        registerClass(numPkg + "UniformGenerator", numPkg + "floats/UniformGenerator");

        // Advancements criterion/critereon -> triggers & predicates splits
        String adv = "net/minecraft/advancements/";
        for (String oldPkg : new String[]{adv + "criterion/", adv + "critereon/"}) {
            for (String trig : new String[]{
                    "SimpleCriterionTrigger", "SimpleCriterionTrigger$SimpleInstance",
                    "UsedEnderEyeTrigger", "ItemUsedOnLocationTrigger", "InventoryChangeTrigger",
                    "InventoryChangeTrigger$TriggerInstance", "InventoryChangeTrigger$TriggerInstance$Slots",
                    "PlayerTrigger", "PlayerTrigger$TriggerInstance", "RecipeUnlockedTrigger",
                    "KilledTrigger", "KilledTrigger$TriggerInstance", "ItemDurabilityTrigger",
                    "KilledByArrowTrigger", "KilledByArrowTrigger$TriggerInstance",
                    "ConsumeItemTrigger", "ConsumeItemTrigger$TriggerInstance",
                    "ConstructBeaconTrigger", "ShotCrossbowTrigger",
                    "EnterBlockTrigger", "EnterBlockTrigger$TriggerInstance",
                    "ItemDurabilityTrigger$TriggerInstance", "ItemUsedOnLocationTrigger$TriggerInstance",
                    "EffectsChangedTrigger", "EffectsChangedTrigger$TriggerInstance",
                    "ChangeDimensionTrigger", "ChangeDimensionTrigger$TriggerInstance",
                    "TameAnimalTrigger", "TameAnimalTrigger$TriggerInstance",
                    "BredAnimalsTrigger", "BredAnimalsTrigger$TriggerInstance",
                    "FilledBucketTrigger", "FilledBucketTrigger$TriggerInstance",
                    "SummonedEntityTrigger", "SummonedEntityTrigger$TriggerInstance",
                    "KilledByCrossbowTrigger", "KilledByCrossbowTrigger$TriggerInstance",
                    "PlayerHurtEntityTrigger", "PlayerHurtEntityTrigger$TriggerInstance",
                    "EntityHurtPlayerTrigger", "EntityHurtPlayerTrigger$TriggerInstance",
                    "ConstructBeaconTrigger$TriggerInstance",
                    "PlayerInteractTrigger", "PlayerInteractTrigger$TriggerInstance"
            }) {
                registerClass(oldPkg + trig, adv + "triggers/" + trig);
            }
            registerClass(adv + "triggers/KilledByCrossbowTrigger", adv + "triggers/KilledByArrowTrigger");
            registerClass(adv + "triggers/KilledByCrossbowTrigger$TriggerInstance", adv + "triggers/KilledByArrowTrigger$TriggerInstance");
            registerClass(oldPkg + "KilledByCrossbowTrigger", adv + "triggers/KilledByArrowTrigger");
            registerClass(oldPkg + "KilledByCrossbowTrigger$TriggerInstance", adv + "triggers/KilledByArrowTrigger$TriggerInstance");
            for (String pred : new String[]{
                    "ItemPredicate", "ItemPredicate$Builder", "MinMaxBounds", "MinMaxBounds$Ints",
                    "MinMaxBounds$Doubles", "DamageSourcePredicate", "DamageSourcePredicate$Builder",
                    "StatePropertiesPredicate", "StatePropertiesPredicate$Builder",
                    "LocationPredicate", "LocationPredicate$Builder",
                    "DataComponentMatchers", "DataComponentMatchers$Builder",
                    "MobEffectsPredicate", "MobEffectsPredicate$Builder",
                    "DistancePredicate", "TagPredicate", "EnchantmentPredicate",
                    "SingleComponentItemPredicate", "NbtPredicate", "LightPredicate"
            }) {
                registerClass(oldPkg + pred, adv + "predicates/" + pred);
            }
            for (String entPred : new String[]{
                    "EntityPredicate", "EntityPredicate$Builder", "EntityTypePredicate",
                    "EntitySubPredicate", "EntityEquipmentPredicate", "EntityEquipmentPredicate$Builder",
                    "PlayerPredicate", "PlayerPredicate$Builder"
            }) {
                registerClass(oldPkg + entPred, adv + "predicates/entity/" + entPred);
            }
        }

        // Additional MC 26.3 package moves verified for Alex's Mobs, Rats, Citadel, Mowzie's Mobs
        registerClass("net/minecraft/BlockUtil", "net/minecraft/util/BlockUtil");
        registerClass("net/minecraft/BlockUtil$FoundRectangle", "net/minecraft/util/BlockUtil$FoundRectangle");
        registerClass("net/minecraft/BlockUtil$IntBounds", "net/minecraft/util/BlockUtil$IntBounds");
        registerClass("net/minecraft/data/worldgen/BootstapContext", "net/minecraft/data/worldgen/BootstrapContext");
        registerClass("net/minecraft/core/BlockSource", "net/minecraft/core/dispenser/BlockSource");
        registerClass("net/minecraft/client/resources/PlayerSkin$Model", "net/minecraft/world/entity/player/PlayerModelType");
        registerClass("net/minecraft/world/item/armortrim/ArmorTrim", "net/minecraft/world/item/equipment/trim/ArmorTrim");
        registerClass("net/minecraft/world/level/block/EnchantmentTableBlock", "net/minecraft/world/level/block/EnchantingTableBlock");
        registerClass("net/minecraft/world/inventory/RecipeHolder", "net/minecraft/world/inventory/RecipeCraftingHolder");
        registerClass("net/minecraft/world/entity/npc/VillagerData", "net/minecraft/world/entity/npc/villager/VillagerData");
        registerClass("net/minecraft/advancements/FrameType", "net/minecraft/advancements/AdvancementType");
        registerClass("net/minecraft/world/level/storage/loot/predicates/LootItemRandomChanceWithLootingCondition",
                "net/minecraft/world/level/storage/loot/predicates/LootItemRandomChanceWithEnchantedBonusCondition");
        registerClass("net/minecraft/world/level/storage/loot/parameters/LootContextParamSet$Builder",
                "net/minecraft/util/context/ContextKeySet$Builder");
        registerClass("net/minecraft/world/entity/animal/Bucketable", "net/minecraft/world/entity/Bucketable");
        registerClass("net/minecraft/world/entity/animal/AbstractFish", "net/minecraft/world/entity/animal/fish/AbstractFish");
        registerClass("net/minecraft/world/entity/animal/AbstractSchoolingFish", "net/minecraft/world/entity/animal/fish/AbstractSchoolingFish");
        registerClass("net/minecraft/world/entity/animal/WaterAnimal", "net/minecraft/world/entity/animal/fish/WaterAnimal");
        registerClass("net/minecraft/world/entity/animal/Pufferfish", "net/minecraft/world/entity/animal/fish/Pufferfish");
        registerClass("net/minecraft/world/entity/animal/Squid", "net/minecraft/world/entity/animal/squid/Squid");
        registerClass("net/minecraft/world/entity/animal/Dolphin", "net/minecraft/world/entity/animal/dolphin/Dolphin");
        registerClass("net/minecraft/world/entity/animal/Bee", "net/minecraft/world/entity/animal/bee/Bee");
        registerClass("net/minecraft/world/entity/animal/Chicken", "net/minecraft/world/entity/animal/chicken/Chicken");
        registerClass("net/minecraft/world/entity/animal/Cow", "net/minecraft/world/entity/animal/cow/Cow");
        registerClass("net/minecraft/world/entity/animal/Rabbit", "net/minecraft/world/entity/animal/rabbit/Rabbit");
        registerClass("net/minecraft/world/entity/animal/PolarBear", "net/minecraft/world/entity/animal/polarbear/PolarBear");
        registerClass("net/minecraft/world/entity/animal/Fox", "net/minecraft/world/entity/animal/fox/Fox");
        registerClass("net/minecraft/world/entity/animal/Ocelot", "net/minecraft/world/entity/animal/feline/Ocelot");
        registerClass("net/minecraft/world/entity/animal/Cat", "net/minecraft/world/entity/animal/feline/Cat");
        registerClass("net/minecraft/world/entity/animal/IronGolem", "net/minecraft/world/entity/animal/golem/IronGolem");
        registerClass("net/minecraft/world/entity/animal/SnowGolem", "net/minecraft/world/entity/animal/golem/SnowGolem");
        registerClass("net/minecraft/world/entity/animal/AbstractGolem", "net/minecraft/world/entity/animal/golem/AbstractGolem");
        registerClass("net/minecraft/world/entity/animal/Turtle", "net/minecraft/world/entity/animal/turtle/Turtle");
        registerClass("net/minecraft/world/entity/animal/Allay", "net/minecraft/world/entity/animal/allay/Allay");
        registerClass("net/minecraft/world/entity/animal/Armadillo", "net/minecraft/world/entity/animal/armadillo/Armadillo");
        registerClass("net/minecraft/world/entity/animal/Axolotl", "net/minecraft/world/entity/animal/axolotl/Axolotl");
        registerClass("net/minecraft/world/entity/animal/Camel", "net/minecraft/world/entity/animal/camel/Camel");
        registerClass("net/minecraft/world/entity/animal/Cod", "net/minecraft/world/entity/animal/fish/Cod");
        registerClass("net/minecraft/world/entity/animal/Salmon", "net/minecraft/world/entity/animal/fish/Salmon");
        registerClass("net/minecraft/world/entity/animal/TropicalFish", "net/minecraft/world/entity/animal/fish/TropicalFish");
        registerClass("net/minecraft/world/entity/animal/Frog", "net/minecraft/world/entity/animal/frog/Frog");
        registerClass("net/minecraft/world/entity/animal/Tadpole", "net/minecraft/world/entity/animal/frog/Tadpole");
        registerClass("net/minecraft/world/entity/animal/Goat", "net/minecraft/world/entity/animal/goat/Goat");
        registerClass("net/minecraft/world/entity/animal/Panda", "net/minecraft/world/entity/animal/panda/Panda");
        registerClass("net/minecraft/world/entity/animal/Pig", "net/minecraft/world/entity/animal/pig/Pig");
        registerClass("net/minecraft/world/entity/animal/Sniffer", "net/minecraft/world/entity/animal/sniffer/Sniffer");
        registerClass("net/minecraft/world/entity/animal/MushroomCow", "net/minecraft/world/entity/animal/cow/MushroomCow");
        registerClass("net/minecraft/world/entity/animal/GlowSquid", "net/minecraft/world/entity/animal/squid/GlowSquid");
        for (String equineName : new String[]{
                "AbstractChestedHorse", "Donkey", "Horse", "Llama", "Markings",
                "Mule", "SkeletonHorse", "SkeletonTrapGoal", "TraderLlama", "Variant", "ZombieHorse"
        }) {
            registerClass("net/minecraft/world/entity/animal/horse/" + equineName,
                    "net/minecraft/world/entity/animal/equine/" + equineName);
        }
        for (String flatEquine : new String[]{
                "AbstractChestedHorse", "Donkey", "Horse", "Llama",
                "Mule", "SkeletonHorse", "TraderLlama", "ZombieHorse"
        }) {
            registerClass("net/minecraft/world/entity/animal/" + flatEquine,
                    "net/minecraft/world/entity/animal/equine/" + flatEquine);
        }
        registerClass("net/minecraft/world/entity/monster/ZombifiedPiglin", "net/minecraft/world/entity/monster/zombie/ZombifiedPiglin");
        registerClass("net/minecraft/world/entity/monster/ZombieVillager", "net/minecraft/world/entity/monster/zombie/ZombieVillager");
        registerClass("net/minecraft/world/entity/monster/Husk", "net/minecraft/world/entity/monster/zombie/Husk");
        registerClass("net/minecraft/world/entity/monster/Drowned", "net/minecraft/world/entity/monster/zombie/Drowned");
        registerClass("net/minecraft/world/entity/monster/Pillager", "net/minecraft/world/entity/monster/illager/Pillager");
        registerClass("net/minecraft/world/entity/monster/Evoker", "net/minecraft/world/entity/monster/illager/Evoker");
        registerClass("net/minecraft/world/entity/monster/Illusioner", "net/minecraft/world/entity/monster/illager/Illusioner");
        registerClass("net/minecraft/world/entity/monster/Vindicator", "net/minecraft/world/entity/monster/illager/Vindicator");
        registerClass("net/minecraft/world/entity/monster/AbstractIllager", "net/minecraft/world/entity/monster/illager/AbstractIllager");
        registerClass("net/minecraft/world/entity/monster/SpellcasterIllager", "net/minecraft/world/entity/monster/illager/SpellcasterIllager");
        registerClass("net/minecraft/world/entity/monster/WitherSkeleton", "net/minecraft/world/entity/monster/skeleton/WitherSkeleton");
        registerClass("net/minecraft/world/entity/monster/Bogged", "net/minecraft/world/entity/monster/skeleton/Bogged");
        registerClass("net/minecraft/world/entity/monster/Breeze", "net/minecraft/world/entity/monster/breeze/Breeze");
        registerClass("net/minecraft/world/entity/monster/Creaking", "net/minecraft/world/entity/monster/creaking/Creaking");
        registerClass("net/minecraft/world/entity/monster/Hoglin", "net/minecraft/world/entity/monster/hoglin/Hoglin");
        registerClass("net/minecraft/world/entity/monster/MagmaCube", "net/minecraft/world/entity/monster/cubemob/MagmaCube");
        registerClass("net/minecraft/world/entity/monster/Piglin", "net/minecraft/world/entity/monster/piglin/Piglin");
        registerClass("net/minecraft/world/entity/monster/PiglinBrute", "net/minecraft/world/entity/monster/piglin/PiglinBrute");
        registerClass("net/minecraft/world/entity/monster/AbstractPiglin", "net/minecraft/world/entity/monster/piglin/AbstractPiglin");
        registerClass("net/minecraft/world/entity/monster/CaveSpider", "net/minecraft/world/entity/monster/spider/CaveSpider");
        registerClass("net/minecraft/world/entity/monster/Warden", "net/minecraft/world/entity/monster/warden/Warden");
        registerClass("net/minecraft/world/entity/npc/VillagerDataHolder", "net/minecraft/world/entity/npc/villager/VillagerDataHolder");
        registerClass("net/minecraft/world/entity/npc/WanderingTraderSpawner", "net/minecraft/world/entity/npc/wanderingtrader/WanderingTraderSpawner");
        registerClass("net/minecraft/world/entity/projectile/SmallFireball", "net/minecraft/world/entity/projectile/hurtingprojectile/SmallFireball");
        registerClass("net/minecraft/world/entity/projectile/DragonFireball", "net/minecraft/world/entity/projectile/hurtingprojectile/DragonFireball");
        registerClass("net/minecraft/world/entity/projectile/WindCharge", "net/minecraft/world/entity/projectile/hurtingprojectile/windcharge/WindCharge");
        registerClass("net/minecraft/world/entity/projectile/AbstractWindCharge", "net/minecraft/world/entity/projectile/hurtingprojectile/windcharge/AbstractWindCharge");
        registerClass("net/minecraft/world/entity/projectile/BreezeWindCharge", "net/minecraft/world/entity/projectile/hurtingprojectile/windcharge/BreezeWindCharge");
        registerClass("net/minecraft/world/entity/projectile/Snowball", "net/minecraft/world/entity/projectile/throwableitemprojectile/Snowball");
        registerClass("net/minecraft/world/entity/projectile/SpectralArrow", "net/minecraft/world/entity/projectile/arrow/SpectralArrow");
        registerClass("net/minecraft/world/entity/projectile/ThrownEgg", "net/minecraft/world/entity/projectile/throwableitemprojectile/ThrownEgg");
        registerClass("net/minecraft/world/entity/projectile/ThrownEnderpearl", "net/minecraft/world/entity/projectile/throwableitemprojectile/ThrownEnderpearl");
        registerClass("net/minecraft/world/entity/projectile/ThrownExperienceBottle", "net/minecraft/world/entity/projectile/throwableitemprojectile/ThrownExperienceBottle");
        registerClass("net/minecraft/world/entity/projectile/ThrownLingeringPotion", "net/minecraft/world/entity/projectile/throwableitemprojectile/ThrownLingeringPotion");
        registerClass("net/minecraft/world/entity/projectile/ThrownSplashPotion", "net/minecraft/world/entity/projectile/throwableitemprojectile/ThrownSplashPotion");
        registerClass("net/minecraft/world/entity/projectile/AbstractThrownPotion", "net/minecraft/world/entity/projectile/throwableitemprojectile/AbstractThrownPotion");
        registerClass("net/minecraft/world/entity/vehicle/AbstractBoat", "net/minecraft/world/entity/vehicle/boat/AbstractBoat");
        registerClass("net/minecraft/world/entity/vehicle/AbstractChestBoat", "net/minecraft/world/entity/vehicle/boat/AbstractChestBoat");
        registerClass("net/minecraft/world/entity/vehicle/ChestBoat", "net/minecraft/world/entity/vehicle/boat/ChestBoat");
        registerClass("net/minecraft/world/entity/vehicle/ChestRaft", "net/minecraft/world/entity/vehicle/boat/ChestRaft");
        registerClass("net/minecraft/world/entity/vehicle/Raft", "net/minecraft/world/entity/vehicle/boat/Raft");
        registerClass("net/minecraft/world/entity/vehicle/MinecartBehavior", "net/minecraft/world/entity/vehicle/minecart/MinecartBehavior");
        registerClass("net/minecraft/world/entity/vehicle/MinecartChest", "net/minecraft/world/entity/vehicle/minecart/MinecartChest");
        registerClass("net/minecraft/world/entity/vehicle/MinecartCommandBlock", "net/minecraft/world/entity/vehicle/minecart/MinecartCommandBlock");
        registerClass("net/minecraft/world/entity/vehicle/MinecartFurnace", "net/minecraft/world/entity/vehicle/minecart/MinecartFurnace");
        registerClass("net/minecraft/world/entity/vehicle/MinecartHopper", "net/minecraft/world/entity/vehicle/minecart/MinecartHopper");
        registerClass("net/minecraft/world/entity/vehicle/MinecartSpawner", "net/minecraft/world/entity/vehicle/minecart/MinecartSpawner");
        registerClass("net/minecraft/world/entity/vehicle/MinecartTNT", "net/minecraft/world/entity/vehicle/minecart/MinecartTNT");
        registerClass("net/minecraft/world/entity/vehicle/NewMinecartBehavior", "net/minecraft/world/entity/vehicle/minecart/NewMinecartBehavior");
        registerClass("net/minecraft/world/entity/vehicle/OldMinecartBehavior", "net/minecraft/world/entity/vehicle/minecart/OldMinecartBehavior");
        registerClass("net/minecraft/world/entity/vehicle/AbstractMinecart", "net/minecraft/world/entity/vehicle/minecart/AbstractMinecart");
        registerClass("net/minecraft/world/entity/vehicle/AbstractMinecartContainer", "net/minecraft/world/entity/vehicle/minecart/AbstractMinecartContainer");
        registerClass("net/minecraft/world/entity/vehicle/Boat$Status", "net/minecraft/world/entity/vehicle/boat/AbstractBoat$Status");
        registerClass("net/minecraft/client/model/LlamaSpitModel", "net/minecraft/client/model/animal/llama/LlamaSpitModel");
        registerClass("net/minecraft/client/model/ChickenModel", "net/minecraft/client/model/animal/chicken/ChickenModel");
        registerClass("net/minecraft/client/model/ElytraModel", "net/minecraft/client/model/object/equipment/ElytraModel");
        registerClass("net/minecraft/client/renderer/chunk/ChunkRenderDispatcher", "net/minecraft/client/renderer/chunk/SectionRenderDispatcher");
        registerClass("net/minecraft/client/model/BookModel", "net/minecraft/client/model/object/book/BookModel");
        registerClass("net/minecraft/client/gui/screens/OptionsSubScreen", "net/minecraft/client/gui/screens/options/OptionsSubScreen");
        registerClass("net/minecraft/client/gui/screens/SkinCustomizationScreen", "net/minecraft/client/gui/screens/options/SkinCustomizationScreen");
        registerClass("net/minecraft/world/level/chunk/ChunkStatus", "net/minecraft/world/level/chunk/status/ChunkStatus");
        registerClass("net/minecraft/world/item/armortrim/TrimPattern", "net/minecraft/world/item/equipment/trim/TrimPattern");
        registerMethod(
                "net/minecraft/client/model/object/boat/BoatModel", "createBodyModel",
                "()Lnet/minecraft/client/model/geom/builders/LayerDefinition;",
                Opcodes.INVOKESTATIC,
                "net/minecraft/client/model/object/boat/BoatModel", "createBoatModel",
                "()Lnet/minecraft/client/model/geom/builders/LayerDefinition;",
                false
        );
        registerMethod(
                "net/minecraft/client/model/BoatModel", "createBodyModel",
                "()Lnet/minecraft/client/model/geom/builders/LayerDefinition;",
                Opcodes.INVOKESTATIC,
                "net/minecraft/client/model/object/boat/BoatModel", "createBoatModel",
                "()Lnet/minecraft/client/model/geom/builders/LayerDefinition;",
                false
        );
        registerMethod(
                "net/minecraft/client/model/ChestBoatModel", "createBodyModel",
                "()Lnet/minecraft/client/model/geom/builders/LayerDefinition;",
                Opcodes.INVOKESTATIC,
                "net/minecraft/client/model/object/boat/BoatModel", "createChestBoatModel",
                "()Lnet/minecraft/client/model/geom/builders/LayerDefinition;",
                false
        );
        registerClass("net/minecraft/world/level/pathfinder/BlockPathTypes", "net/minecraft/world/level/pathfinder/PathType");
        String ptDesc = "Lnet/minecraft/world/level/pathfinder/PathType;";
        for (String[] ptPair : new String[][]{
                {"DANGER_FIRE", "FIRE_IN_NEIGHBOR"},
                {"DAMAGE_FIRE", "FIRE"},
                {"DANGER_OTHER", "DAMAGING_IN_NEIGHBOR"},
                {"DAMAGE_OTHER", "DAMAGING"},
                {"DANGER_POWDER_SNOW", "ON_TOP_OF_POWDER_SNOW"},
                {"DANGER_TRAPDOOR", "ON_TOP_OF_TRAPDOOR"}
        }) {
            registerField("net/minecraft/world/level/pathfinder/BlockPathTypes", ptPair[0], "Lnet/minecraft/world/level/pathfinder/BlockPathTypes;",
                    "net/minecraft/world/level/pathfinder/PathType", ptPair[1], ptDesc);
            registerField("net/minecraft/world/level/pathfinder/PathType", ptPair[0], ptDesc,
                    "net/minecraft/world/level/pathfinder/PathType", ptPair[1], ptDesc);
        }
    }

    private void registerRemovedMcShims() {
        String mcPkg = "io/github/mcbridge/shim/mc/";
        String toolsCls = mcPkg + "LegacyToolAndArmorItems";
        registerClass("net/minecraft/world/item/Tier", toolsCls + "$LegacyTier");
        registerClass("net/minecraft/world/item/Tiers", toolsCls + "$LegacyTiers");
        registerClass("net/minecraft/world/item/PickaxeItem", toolsCls + "$LegacyPickaxeItem");
        registerClass("net/minecraft/world/item/DiggerItem", toolsCls + "$LegacyDiggerItem");
        registerClass("net/minecraft/world/item/AxeItem", toolsCls + "$LegacyAxeItem");
        registerClass("net/minecraft/world/item/ShovelItem", toolsCls + "$LegacyShovelItem");
        registerClass("net/minecraft/world/item/HoeItem", toolsCls + "$LegacyHoeItem");
        registerClass("net/minecraft/world/item/DyeableArmorItem", toolsCls + "$LegacyDyeableArmorItem");
        registerClass("net/minecraft/world/item/SwordItem", toolsCls + "$LegacySwordItem");
        registerClass("net/minecraft/world/item/ArmorItem", toolsCls + "$LegacyArmorItem");
        registerClass("net/minecraft/world/item/ArmorItem$Type", toolsCls + "$LegacyArmorItem$Type");
        registerClass("net/minecraft/world/item/ArmorMaterial$Layer", toolsCls + "$LegacyArmorMaterial$Layer");
        registerClass("net/minecraft/world/item/SignItem", toolsCls + "$LegacySignItem");
        registerClass("net/minecraft/world/item/ItemNameBlockItem", toolsCls + "$LegacyItemNameBlockItem");
        registerClass("net/minecraft/world/item/Equipable", toolsCls + "$LegacyEquipable");
        registerClass("net/minecraft/world/item/ElytraItem", toolsCls + "$LegacyElytraItem");
        registerClass("net/minecraft/world/level/block/ChestBlock", mcPkg + "LegacyWorldgenAndDataBridge$LegacyChestBlock");
        registerMethod(
                "net/minecraft/world/item/CreativeModeTab", "builder", "()Lnet/minecraft/world/item/CreativeModeTab$Builder;",
                Opcodes.INVOKESTATIC,
                mcPkg + "LegacyWorldgenAndDataBridge", "createCreativeModeTabBuilder", "()Lnet/minecraft/world/item/CreativeModeTab$Builder;",
                false
        );
        registerMethod(
                "net/minecraft/world/level/levelgen/feature/Feature", "isReplaceable",
                "(Lnet/minecraft/tags/TagKey;)Ljava/util/function/Predicate;",
                Opcodes.INVOKESTATIC,
                mcPkg + "LegacyWorldgenAndDataBridge$LegacyAbstractFeature", "isReplaceable",
                "(Lnet/minecraft/tags/TagKey;)Ljava/util/function/Predicate;",
                false
        );
        registerMethod(
                "net/minecraft/world/item/crafting/RecipeType", "simple",
                "(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/world/item/crafting/RecipeType;",
                Opcodes.INVOKESTATIC,
                mcPkg + "LegacyWorldgenAndDataBridge", "createSimpleRecipeType",
                "(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/world/item/crafting/RecipeType;",
                false
        );

        String typesCls = mcPkg + "LegacyVanillaTypesBridge";
        registerClass("net/minecraft/world/InteractionResultHolder", typesCls + "$InteractionResultHolder");
        registerClass("net/minecraft/world/ItemInteractionResult", typesCls + "$ItemInteractionResult");
        registerClass("net/minecraft/util/FastColor", typesCls + "$FastColor");
        registerClass("net/minecraft/util/FastColor$ARGB32", typesCls + "$FastColor$ARGB32");
        registerClass("net/minecraft/util/FastColor$ABGR32", typesCls + "$FastColor$ABGR32");
        registerClass("net/minecraft/world/level/block/entity/BlockEntityType$Builder", typesCls + "$BlockEntityTypeBuilder");
        registerClass("net/minecraft/util/KeyDispatchDataCodec", typesCls + "$KeyDispatchDataCodec");
        registerClass("net/minecraft/world/level/levelgen/structure/StructurePieceAccessor", "net/minecraft/world/level/levelgen/structure/pieces/StructurePiecesBuilder");
        registerClass("net/minecraft/advancements/criterion/ContextAwarePredicate", "net/minecraft/core/Holder");
        registerClass("net/minecraft/advancements/critereon/ContextAwarePredicate", "net/minecraft/core/Holder");
        registerClass("net/minecraft/world/level/storage/loot/providers/number/NumberProvider", typesCls + "$NumberProvider");
        registerClass("net/minecraft/world/level/storage/loot/providers/number/NumberProviders", typesCls + "$NumberProviders");
        registerClass("net/minecraft/world/level/block/entity/FuelValues", typesCls + "$FuelValues");
        registerClass("net/minecraft/world/level/saveddata/SavedData$Factory", typesCls + "$SavedDataFactory");
        registerClass("net/minecraft/world/level/saveddata/SavedDataType$Factory", typesCls + "$SavedDataFactory");
        registerClass("net/minecraft/world/level/portal/DimensionTransition", typesCls + "$DimensionTransition");
        registerClass("net/minecraft/world/level/portal/DimensionTransition$PostDimensionTransition", typesCls + "$DimensionTransition$PostDimensionTransition");
        registerClass("net/minecraft/world/level/block/DirtPathBlock", typesCls + "$LegacyDirtPathBlock");
        registerClass("net/minecraft/network/protocol/game/ServerboundSwingPacket", typesCls + "$ServerboundSwingPacket");
        registerClass("net/minecraft/world/item/alchemy/PotionUtils", typesCls + "$PotionUtils");
        registerClass("net/minecraft/util/random/WeightedEntry$IntrusiveBase", typesCls + "$WeightedEntryIntrusiveBase");
        registerClass("net/minecraft/util/random/SimpleWeightedRandomList", typesCls + "$SimpleWeightedRandomList");
        registerClass("net/minecraft/util/random/SimpleWeightedRandomList$Builder", typesCls + "$SimpleWeightedRandomList$Builder");
        registerClass("net/minecraft/util/random/WeightedEntry", typesCls + "$WeightedEntry");
        registerClass("net/minecraft/util/random/WeightedEntry$Wrapper", typesCls + "$WeightedEntry$Wrapper");
        registerClass("net/minecraft/world/entity/Saddleable", typesCls + "$Saddleable");
        registerClass("net/minecraft/world/item/alchemy/PotionBrewing", typesCls + "$PotionBrewing");
        registerClass("net/minecraft/world/item/alchemy/PotionBrewing$Builder", typesCls + "$PotionBrewing$Builder");

        String cliCls = mcPkg + "LegacyClientShims";
        registerClass("net/minecraft/client/gui/GuiGraphics", cliCls + "$GuiGraphics");
        registerClass("net/minecraft/client/renderer/MultiBufferSource", cliCls + "$MultiBufferSource");
        registerClass("net/minecraft/client/renderer/MultiBufferSource$BufferSource", cliCls + "$MultiBufferSource$BufferSource");
        registerClass("net/minecraft/client/renderer/OutlineBufferSource", cliCls + "$OutlineBufferSource");
        registerClass("net/minecraft/client/renderer/RenderType$CompositeState", cliCls + "$CompositeState");
        registerClass("net/minecraft/client/renderer/RenderType$CompositeState$CompositeStateBuilder", cliCls + "$CompositeState$CompositeStateBuilder");
        registerClass("net/minecraft/client/renderer/RenderType$CompositeRenderType", "net/minecraft/client/renderer/rendertype/RenderType");
        for (String shard : new String[]{
                "", "$EmptyTextureStateShard", "$TextureStateShard", "$CullStateShard",
                "$LightmapStateShard", "$OverlayStateShard", "$WriteMaskStateShard",
                "$TransparencyStateShard", "$DepthTestStateShard", "$OutputStateShard",
                "$TexturingStateShard", "$OffsetTexturingStateShard", "$ShaderStateShard"
        }) {
            registerClass("net/minecraft/client/renderer/RenderStateShard" + shard, cliCls + "$RenderStateShard" + shard);
        }
        registerClass("net/minecraft/client/resources/model/BakedModel", cliCls + "$BakedModel");
        registerClass("net/minecraft/client/renderer/ShaderInstance", cliCls + "$ShaderInstance");
        registerClass("net/minecraft/client/renderer/EffectInstance", cliCls + "$EffectInstance");
        registerClass("com/mojang/blaze3d/shaders/AbstractUniform", cliCls + "$AbstractUniform");
        registerClass("net/minecraft/client/model/HierarchicalModel", cliCls + "$HierarchicalModel");
        registerClass("net/minecraft/client/renderer/BlockEntityWithoutLevelRenderer", cliCls + "$BlockEntityWithoutLevelRenderer");
        registerClass("net/minecraft/client/renderer/ItemBlockRenderTypes", cliCls + "$ItemBlockRenderTypes");
        registerClass("net/minecraft/client/renderer/item/ItemProperties", cliCls + "$ItemProperties");
        registerClass("net/minecraft/client/renderer/item/ItemPropertyFunction", cliCls + "$ItemPropertyFunction");
        registerClass("net/minecraft/client/renderer/item/ClampedItemPropertyFunction", cliCls + "$ClampedItemPropertyFunction");
        registerClass("net/minecraft/client/color/item/ItemColor", cliCls + "$ItemColor");
        registerClass("net/minecraft/client/gui/LayeredDraw", cliCls + "$LayeredDraw");
        registerClass("net/minecraft/client/gui/LayeredDraw$Layer", cliCls + "$LayeredDraw$Layer");
        registerClass("net/minecraft/client/particle/ParticleEngine$SpriteParticleRegistration", cliCls + "$ParticleSpriteRegistration");
        registerClass("net/minecraft/client/particle/TextureSheetParticle", cliCls + "$TextureSheetParticle");
        registerClass("net/minecraft/client/gui/screens/inventory/EffectRenderingInventoryScreen", cliCls + "$EffectRenderingInventoryScreen");
        registerClass("net/minecraft/client/renderer/feature/ModelPartFeatureRenderer", cliCls + "$ModelPartFeatureRenderer");
        registerClass("net/minecraft/client/renderer/SubmitNodeStorage$ModelSubmit", cliCls + "$ModelPartFeatureRenderer$ModelSubmit");
        registerClass("com/mojang/blaze3d/platform/GlStateManager$DestFactor", cliCls + "$DestFactor");
        registerClass("com/mojang/blaze3d/platform/GlStateManager$SourceFactor", cliCls + "$SourceFactor");
        registerClass("com/mojang/blaze3d/platform/DestFactor", cliCls + "$DestFactor");
        registerClass("com/mojang/blaze3d/platform/SourceFactor", cliCls + "$SourceFactor");

        // Extended Client & Blaze3D Shims
        registerClass("net/minecraft/client/renderer/LightTexture", cliCls + "$LightTexture");
        registerClass("net/minecraft/client/renderer/ItemInHandRenderer", cliCls + "$ItemInHandRenderer");
        registerClass("net/minecraft/client/renderer/entity/ItemRenderer", cliCls + "$ItemRenderer");
        registerClass("net/minecraft/client/renderer/block/BlockRenderDispatcher", cliCls + "$BlockRenderDispatcher");
        registerClass("net/minecraft/client/renderer/ShapeRenderer", cliCls + "$ShapeRenderer");
        registerClass("net/minecraft/client/renderer/DynamicUniformStorage", cliCls + "$DynamicUniformStorage");
        registerClass("net/minecraft/client/renderer/DynamicUniformStorage$DynamicUniform", cliCls + "$DynamicUniformStorage$DynamicUniform");
        registerClass("net/minecraft/client/renderer/DynamicUniforms", cliCls + "$DynamicUniforms");
        registerClass("net/minecraft/client/renderer/DynamicUniforms$Transform", cliCls + "$DynamicUniforms$Transform");
        registerClass("net/minecraft/client/renderer/rendertype/OutputTarget", cliCls + "$OutputTarget");
        registerClass("com/mojang/blaze3d/vertex/Tesselator", cliCls + "$Tesselator");
        registerClass("com/mojang/blaze3d/vertex/BufferBuilder$RenderedBuffer", cliCls + "$RenderedBufferShim");
        registerClass("com/mojang/blaze3d/vertex/BufferUploader", cliCls + "$BufferUploader");
        registerClass("com/mojang/blaze3d/vertex/VertexBuffer", cliCls + "$VertexBuffer");
        registerClass("com/mojang/blaze3d/vertex/VertexBuffer$Usage", cliCls + "$VertexBuffer$Usage");
        registerClass("com/mojang/blaze3d/shaders/FogShape", cliCls + "$FogShape");
        registerClass("net/minecraft/client/renderer/FogRenderer", cliCls + "$FogRenderer");
        registerClass("net/minecraft/client/renderer/FogRenderer$FogMode", cliCls + "$FogRenderer$FogMode");
        registerClass("com/mojang/blaze3d/vertex/VertexFormatElement$Type", cliCls + "$VertexFormatElementType");
        registerClass("com/mojang/blaze3d/vertex/VertexFormatElement$Usage", cliCls + "$VertexFormatElementUsage");
        registerClass("net/minecraft/world/item/equipment/trim/MaterialAssetGroup", cliCls + "$MaterialAssetGroup");
        registerClass("net/minecraft/world/item/equipment/trim/MaterialAssetGroup$AssetInfo", cliCls + "$MaterialAssetGroup$AssetInfo");
        registerClass("net/minecraft/client/color/block/BlockColor", cliCls + "$BlockColor");
        registerClass("net/minecraft/client/renderer/ItemModelShaper", cliCls + "$ItemModelShaper");
        registerClass("net/minecraft/client/renderer/DimensionSpecialEffects", cliCls + "$DimensionSpecialEffects");
        registerClass("net/minecraft/client/renderer/DimensionSpecialEffects$SkyType", cliCls + "$DimensionSpecialEffects$SkyType");
        registerClass("net/minecraft/client/resources/TextureAtlasHolder", cliCls + "$TextureAtlasHolder");
        registerClass("net/minecraft/world/inventory/ClickType", cliCls + "$ClickType");
        registerClass("net/minecraft/client/resources/model/Material", cliCls + "$Material");
        registerClass("net/minecraft/client/resources/model/ModelResourceLocation", cliCls + "$ModelResourceLocation");
        registerClass("net/minecraft/client/resources/model/ModelState", cliCls + "$ModelState");
        registerClass("net/minecraft/client/renderer/block/model/BakedQuad", cliCls + "$BakedQuad");
        registerClass("net/minecraft/client/renderer/block/model/BlockElement", cliCls + "$BlockElement");
        registerClass("net/minecraft/client/renderer/block/model/BlockElementFace", cliCls + "$BlockElementFace");
        registerClass("net/minecraft/client/renderer/block/model/BlockElementRotation", cliCls + "$BlockElementRotation");
        registerClass("net/minecraft/client/renderer/block/model/BlockFaceUV", cliCls + "$BlockFaceUV");
        registerClass("net/minecraft/client/renderer/block/model/BlockModel$GuiLight", cliCls + "$BlockModelGuiLight");
        registerClass("net/minecraft/client/renderer/block/model/FaceBakery", cliCls + "$FaceBakery");
        registerClass("net/minecraft/client/renderer/block/model/ItemModelGenerator", cliCls + "$ItemModelGenerator");
        registerClass("net/minecraft/client/renderer/block/model/ItemOverrides", cliCls + "$ItemOverrides");
        registerClass("net/minecraft/client/renderer/block/model/ItemTransform", cliCls + "$ItemTransform");
        registerClass("net/minecraft/client/renderer/block/model/ItemTransforms", cliCls + "$ItemTransforms");
        registerClass("net/minecraft/client/ParticleStatus", cliCls + "$ParticleStatus");
        registerClass("net/minecraft/client/Timer", cliCls + "$Timer");
        registerClass("net/minecraft/client/gui/MapRenderer", cliCls + "$MapRenderer");
        registerClass("net/minecraft/client/model/monster/zombie/AbstractZombieModel", cliCls + "$AbstractZombieModelShim");
        registerClass("net/minecraft/client/model/ListModel", cliCls + "$ListModel");
        registerClass("net/minecraft/client/model/AgeableListModel", cliCls + "$ListModel");
        registerClass("net/minecraft/client/renderer/entity/layers/ElytraLayer", cliCls + "$ElytraLayerShim");
        registerClass("net/minecraft/client/renderer/entity/player/PlayerRenderer", cliCls + "$PlayerRendererShim");
        registerClass("org/lwjgl/glfw/GLFW", cliCls + "$LegacyGlfwBridge");
        registerClass("net/minecraft/client/renderer/block/BlockModelShaper", cliCls + "$BlockModelShaper");
        registerClass("net/minecraft/client/renderer/block/LiquidBlockRenderer", cliCls + "$LiquidBlockRenderer");
        registerClass("net/minecraft/client/color/item/ItemColors", cliCls + "$ItemColors");
        registerClass("com/mojang/blaze3d/vertex/VertexMultiConsumer", cliCls + "$VertexMultiConsumer");
        registerClass("net/minecraft/client/renderer/blockentity/SignRenderer$SignModel", cliCls + "$SignModel");
        registerClass("net/minecraft/client/renderer/blockentity/HangingSignRenderer$HangingSignModel", cliCls + "$HangingSignModel");
        registerClass("net/minecraft/client/renderer/RenderStateShard$LayeringStateShard", cliCls + "$RenderStateShardLayering");
        registerClass("net/minecraft/client/renderer/RenderStateShard$MultiTextureStateShard", cliCls + "$RenderStateShardMultiTexture");
        registerClass("net/minecraft/client/renderer/RenderStateShard$MultiTextureStateShard$Builder", cliCls + "$RenderStateShardMultiTexture$Builder");
        registerClass("net/minecraft/client/renderer/chunk/ChunkRenderDispatcher$RenderChunk", cliCls + "$ChunkRenderDispatcherRenderChunk");
        registerClass("net/minecraft/client/renderer/block/model/ItemTransforms$Deserializer", cliCls + "$ItemTransformsDeserializer");
        registerClass("net/minecraft/client/renderer/block/model/ItemTransform$Deserializer", cliCls + "$ItemTransformDeserializer");
        registerClass("net/minecraft/client/renderer/block/model/ItemOverride", cliCls + "$ItemOverride");
        registerClass("net/minecraft/client/renderer/block/model/ItemOverride$Deserializer", cliCls + "$ItemOverride$Deserializer");
        registerClass("net/minecraft/client/renderer/block/model/BlockElement$Deserializer", cliCls + "$BlockElementDeserializer");
        registerClass("net/minecraft/client/renderer/block/model/BlockElementFace$Deserializer", cliCls + "$BlockElementFaceDeserializer");
        registerClass("net/minecraft/client/renderer/block/model/BlockFaceUV$Deserializer", cliCls + "$BlockFaceUVDeserializer");
        registerClass("net/minecraft/client/resources/MobEffectTextureManager", cliCls + "$MobEffectTextureManager");
        registerClass("com/mojang/blaze3d/pipeline/RenderCall", cliCls + "$RenderCall");
        registerClass("com/mojang/blaze3d/vertex/VertexMultiConsumer$Double", cliCls + "$VertexMultiConsumerDouble");
        registerClass("net/minecraft/client/renderer/OutlineBufferSource$EntityOutlineGenerator", cliCls + "$OutlineEntityOutlineGenerator");
        registerClass("net/minecraft/client/resources/metadata/texture/TextureMetadataSectionSerializer", cliCls + "$TextureMetadataSectionSerializer");
        registerClass("net/minecraft/client/resources/metadata/animation/AnimationMetadataSection$FrameOutput", cliCls + "$AnimationFrameOutput");
        registerClass("net/minecraft/client/resources/metadata/animation/AnimationMetadataSectionSerializer", cliCls + "$AnimationMetadataSectionSerializer");

        String entCls = mcPkg + "LegacyEntityBridge";
        registerClass("net/minecraft/world/entity/animal/FlyingAnimal", entCls + "$FlyingAnimal");
        registerClass("net/minecraft/world/entity/PowerableMob", entCls + "$PowerableMob");
        registerClass("net/minecraft/world/entity/ai/goal/TryFindWaterGoal", entCls + "$TryFindWaterGoal");
        registerClass("net/minecraft/world/entity/ai/goal/FollowBoatGoal", entCls + "$FollowBoatGoal");
        registerClass("net/minecraft/core/dispenser/AbstractProjectileDispenseBehavior", entCls + "$AbstractProjectileDispenseBehavior");

        // Worldgen, DataGen, Loot, GameRules & Misc Vanilla Shims
        String wgCls = mcPkg + "LegacyWorldgenAndDataBridge";
        registerClass("net/minecraft/world/level/GameRules$Value", wgCls + "$GameRulesValue");
        registerClass("net/minecraft/world/level/GameRules$BooleanValue", wgCls + "$BooleanValue");
        registerClass("net/minecraft/world/level/GameRules$IntegerValue", wgCls + "$IntegerValue");
        registerClass("net/minecraft/world/level/GameRules$Type", wgCls + "$GameRulesType");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/FeatureConfiguration", wgCls + "$FeatureConfiguration");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/NoneFeatureConfiguration", wgCls + "$NoneFeatureConfiguration");
        registerClass("net/minecraft/world/level/levelgen/feature/ConfiguredFeature", wgCls + "$ConfiguredFeature");
        registerClass("net/minecraft/world/level/levelgen/feature/FeaturePlaceContext", wgCls + "$FeaturePlaceContext");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/OreConfiguration", wgCls + "$OreConfiguration");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/OreConfiguration$TargetBlockState", wgCls + "$OreConfiguration$TargetBlockState");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/TreeConfiguration", wgCls + "$TreeConfiguration");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/TreeConfiguration$TreeConfigurationBuilder", wgCls + "$TreeConfiguration$TreeConfigurationBuilder");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/BlockStateConfiguration", wgCls + "$BlockStateConfiguration");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/DiskConfiguration", wgCls + "$DiskConfiguration");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/HugeMushroomFeatureConfiguration", wgCls + "$HugeMushroomFeatureConfiguration");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/RandomBooleanFeatureConfiguration", wgCls + "$RandomBooleanFeatureConfiguration");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/RandomFeatureConfiguration", wgCls + "$RandomFeatureConfiguration");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/RandomPatchConfiguration", wgCls + "$RandomPatchConfiguration");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/SimpleBlockConfiguration", wgCls + "$SimpleBlockConfiguration");
        registerClass("net/minecraft/world/level/levelgen/feature/LakeFeature$Configuration", wgCls + "$LakeConfiguration");
        registerClass("net/minecraft/world/level/levelgen/feature/stateproviders/RuleBasedBlockStateProvider", wgCls + "$RuleBasedBlockStateProvider");
        registerClass("net/minecraft/world/level/levelgen/placement/PlacementModifierType", wgCls + "$PlacementModifierType");
        registerClass("net/minecraft/world/level/levelgen/placement/RandomOffsetPlacement", wgCls + "$RandomOffsetPlacement");
        registerClass("net/minecraft/world/level/levelgen/carver/CarverConfiguration", wgCls + "$CarverConfiguration");
        registerClass("net/minecraft/world/level/levelgen/carver/CarvingContext", wgCls + "$CarvingContext");
        registerClass("net/minecraft/world/level/levelgen/carver/CaveCarverConfiguration", wgCls + "$CaveCarverConfiguration");
        registerClass("net/minecraft/world/level/levelgen/carver/CanyonCarverConfiguration", wgCls + "$CanyonCarverConfiguration");
        registerClass("net/minecraft/world/level/levelgen/carver/ConfiguredWorldCarver", wgCls + "$ConfiguredWorldCarver");
        registerClass("net/minecraft/world/level/chunk/CarvingMask", wgCls + "$CarvingMask");
        registerClass("net/minecraft/world/level/levelgen/GenerationStep$Carving", wgCls + "$GenerationStep$Carving");
        registerClass("net/minecraft/world/level/levelgen/synth/ImprovedNoise", wgCls + "$ImprovedNoise");
        registerClass("net/minecraft/world/level/levelgen/synth/PerlinSimplexNoise", wgCls + "$PerlinSimplexNoise");
        registerClass("net/minecraft/world/level/levelgen/synth/NormalNoise$NoiseParameters", wgCls + "$NoiseParameters");
        registerField(
                "net/minecraft/world/level/levelgen/densityfunction/DensityFunction",
                "HOLDER_HELPER_CODEC", "Lcom/mojang/serialization/Codec;",
                "net/minecraft/world/level/levelgen/densityfunction/DensityFunction",
                "CODEC", "Lcom/mojang/serialization/Codec;"
        );
        registerField(
                "net/minecraft/world/level/levelgen/DensityFunction",
                "HOLDER_HELPER_CODEC", "Lcom/mojang/serialization/Codec;",
                "net/minecraft/world/level/levelgen/densityfunction/DensityFunction",
                "CODEC", "Lcom/mojang/serialization/Codec;"
        );
        registerField(
                "net/minecraft/world/level/storage/loot/parameters/LootContextParamSets",
                "REGISTRY", "Lcom/google/common/collect/BiMap;",
                wgCls, "LOOT_CONTEXT_PARAM_SETS_REGISTRY", "Lcom/google/common/collect/BiMap;"
        );
        registerClass("net/minecraft/world/level/levelgen/DensityFunction$FunctionContext", wgCls + "$FunctionContext");
        registerClass("net/minecraft/world/level/levelgen/DensityFunction$SinglePointContext", wgCls + "$SinglePointContext");
        registerClass("net/minecraft/world/level/levelgen/DensityFunction$Visitor", wgCls + "$DensityVisitor");
        registerClass("net/minecraft/world/level/levelgen/DensityFunction$SimpleFunction", wgCls + "$SimpleDensityFunctionShim");
        registerClass("net/minecraft/world/level/levelgen/DensityFunctions$BeardifierOrMarker", wgCls + "$BeardifierOrMarker");
        registerClass("net/minecraft/core/RegistrySetBuilder$RegistryBootstrap", "net/minecraft/core/registries/SingleRegistryBootstrap");
        registerClass("net/minecraft/data/tags/TagsProvider$TagAppender", wgCls + "$TagAppender");
        registerClass("net/minecraft/data/tags/IntrinsicHolderTagsProvider", wgCls + "$IntrinsicHolderTagsProvider");
        registerClass("net/minecraft/data/tags/IntrinsicHolderTagsProvider$IntrinsicTagAppender", wgCls + "$IntrinsicTagAppender");
        registerClass("net/minecraft/data/tags/KeyTagProvider", wgCls + "$KeyTagProvider");
        registerClass("net/minecraft/advancements/critereon/AbstractCriterionTriggerInstance", wgCls + "$AbstractCriterionTriggerInstance");
        registerClass("net/minecraft/advancements/criterion/AbstractCriterionTriggerInstance", wgCls + "$AbstractCriterionTriggerInstance");
        registerClass("net/minecraft/advancements/critereon/DeserializationContext", wgCls + "$DeserializationContext");
        registerClass("net/minecraft/advancements/criterion/DeserializationContext", wgCls + "$DeserializationContext");
        registerClass("net/minecraft/advancements/critereon/SerializationContext", wgCls + "$SerializationContext");
        registerClass("net/minecraft/advancements/criterion/SerializationContext", wgCls + "$SerializationContext");
        registerClass("net/minecraft/server/packs/resources/SimpleJsonResourceReloadListener", wgCls + "$LegacySimpleJsonResourceReloadListener");
        registerClass("net/minecraft/data/tags/ItemTagsProvider", wgCls + "$ItemTagsProvider");
        registerClass("net/minecraft/data/recipes/RecipeProvider$Runner", wgCls + "$RecipeProviderRunner");
        registerClass("net/minecraft/data/recipes/FinishedRecipe", wgCls + "$FinishedRecipe");
        registerClass("net/minecraft/data/recipes/SingleItemRecipeBuilder$Result", wgCls + "$SingleItemResult");
        registerClass("net/minecraft/world/entity/npc/VillagerTrades$ItemListing", wgCls + "$VillagerItemListing");
        registerClass("net/minecraft/world/entity/npc/VillagerTrades$EmeraldForItems", wgCls + "$EmeraldForItems");
        registerClass("net/minecraft/world/entity/npc/VillagerTrades$ItemsForEmeralds", wgCls + "$ItemsForEmeralds");
        registerClass("net/minecraft/world/level/storage/loot/LootDataManager", wgCls + "$LootDataManager");
        registerClass("net/minecraft/world/level/storage/loot/Serializer", wgCls + "$LootSerializer");
        registerClass("net/minecraft/world/level/storage/loot/entries/LootPoolSingletonContainer$Builder", wgCls + "$LootPoolSingletonBuilder");
        registerClass("net/minecraft/world/level/storage/loot/parameters/LootContextParamSet", "net/minecraft/util/context/ContextKeySet");
        registerClass("net/minecraft/world/level/storage/loot/parameters/LootContextParam", "net/minecraft/util/context/ContextKey");
        registerClass("net/minecraft/world/level/storage/loot/predicates/LootItemBlockStatePropertyCondition", wgCls + "$LootItemBlockStatePropertyCondition");
        registerClass("net/minecraft/world/level/storage/loot/predicates/LootItemBlockStatePropertyCondition$Builder", wgCls + "$LootItemBlockStatePropertyCondition$Builder");
        registerClass("net/minecraft/world/level/storage/loot/functions/LootItemConditionalFunction$Serializer", wgCls + "$LootConditionalSerializer");
        registerClass("net/minecraft/world/level/storage/loot/functions/LootItemFunctionType", wgCls + "$LootItemFunctionType");
        registerClass("net/minecraft/world/level/storage/loot/predicates/LootItemConditionType", wgCls + "$LootItemConditionType");
        registerClass("net/minecraft/world/level/block/AbstractGlassBlock", wgCls + "$AbstractGlassBlock");
        registerClass("net/minecraft/world/level/block/MossBlock", wgCls + "$MossBlock");
        registerClass("net/minecraft/world/entity/FlyingMob", wgCls + "$FlyingMob");
        registerClass("net/minecraft/world/entity/MobType", wgCls + "$MobType");
        registerClass("net/minecraft/world/entity/vehicle/Boat$Type", wgCls + "$BoatType");
        registerClass("net/minecraft/world/level/saveddata/maps/MapDecoration$Type", wgCls + "$MapDecorationType");
        registerClass("net/minecraft/world/level/block/PressurePlateBlock$Sensitivity", wgCls + "$PressurePlateSensitivity");
        registerClass("net/minecraft/world/level/block/grower/AbstractTreeGrower", wgCls + "$AbstractTreeGrower");
        registerClass("net/minecraft/world/level/block/grower/AbstractMegaTreeGrower", wgCls + "$AbstractMegaTreeGrower");
        registerClass("net/minecraft/network/chat/HoverEvent$ItemStackInfo", wgCls + "$HoverEventItemStackInfo");
        registerClass("net/minecraft/util/valueproviders/IntProviderType", wgCls + "$IntProviderType");
        registerClass("net/minecraft/world/item/component/MapItemColor", wgCls + "$MapItemColor");
        registerClass("net/minecraft/world/item/BannerPatternItem", wgCls + "$BannerPatternItem");
        registerClass("net/minecraft/world/item/BowlFoodItem", wgCls + "$BowlFoodItem");
        registerClass("net/minecraft/world/item/ComplexItem", wgCls + "$ComplexItem");
        registerClass("net/minecraft/world/item/DyeableLeatherItem", wgCls + "$DyeableLeatherItem");
        registerClass("net/minecraft/world/item/EnchantedBookItem", wgCls + "$EnchantedBookItem");
        registerClass("net/minecraft/world/item/RecordItem", wgCls + "$RecordItem");
        registerClass("net/minecraft/world/item/TieredItem", wgCls + "$TieredItem");
        registerClass("net/minecraft/world/item/crafting/SimpleCraftingRecipeSerializer", wgCls + "$SimpleCraftingRecipeSerializer");
        registerClass("net/minecraft/world/item/crafting/SimpleCraftingRecipeSerializer$Factory", wgCls + "$SimpleCraftingRecipeSerializer$Factory");
        registerClass("net/minecraft/world/item/enchantment/Enchantment$Rarity", wgCls + "$EnchantmentRarity");
        registerClass("net/minecraft/world/item/enchantment/EnchantmentCategory", wgCls + "$EnchantmentCategory");
        registerClass("net/minecraft/util/random/Weight", wgCls + "$Weight");
        registerClass("net/minecraft/util/random/WeightedRandomList", wgCls + "$WeightedRandomList");
        registerClass("net/minecraft/util/LazyLoadedValue", wgCls + "$LazyLoadedValue");
        registerClass("net/minecraft/util/Tuple", wgCls + "$Tuple");
        registerClass("net/minecraft/network/FriendlyByteBuf$Reader", wgCls + "$BufReader");
        registerClass("net/minecraft/network/FriendlyByteBuf$Writer", wgCls + "$BufWriter");
        registerClass("net/minecraft/network/chat/Component$Serializer", wgCls + "$ComponentSerializer");
        registerClass("net/minecraft/core/particles/ParticleOptions$Deserializer", wgCls + "$ParticleDeserializer");
        registerClass("net/minecraft/world/level/portal/PortalInfo", wgCls + "$PortalInfo");
        registerClass("net/minecraft/world/level/levelgen/carver/CarverDebugSettings", wgCls + "$CarverDebugSettings");
        registerClass("net/minecraft/world/level/block/entity/BannerPattern$Builder", wgCls + "$BannerPatternBuilder");
        registerClass("net/minecraft/world/entity/npc/VillagerTrades$ItemsAndEmeraldsToItems", wgCls + "$ItemsAndEmeraldsToItems");
        registerClass("net/minecraft/world/level/storage/loot/entries/LootTableReference", wgCls + "$LootTableReference");
        registerClass("net/minecraft/world/level/storage/loot/functions/LootingEnchantFunction", wgCls + "$LootingEnchantFunction");
        registerClass("net/minecraft/world/level/storage/loot/functions/LootingEnchantFunction$Builder", wgCls + "$LootingEnchantFunction$Builder");
        registerClass("net/minecraft/data/models/ItemModelGenerators", wgCls + "$ItemModelGenerators");
        registerClass("net/minecraft/data/models/ItemModelGenerators$TrimModelData", wgCls + "$ItemModelGenerators$TrimModelData");
        registerClass("net/minecraft/world/item/enchantment/FrostWalkerEnchantment", wgCls + "$FrostWalkerEnchantment");
        registerClass("net/minecraft/world/level/levelgen/feature/stateproviders/NoiseProvider", wgCls + "$LegacyNoiseProvider");
        registerClass("net/minecraft/world/level/levelgen/SurfaceRules$Context", wgCls + "$SurfaceRulesContext");
        registerClass("net/minecraft/world/level/levelgen/SurfaceRules$SurfaceRule", wgCls + "$SurfaceRulesSurfaceRule");
        registerClass("net/minecraft/server/level/progress/ChunkProgressListenerFactory", wgCls + "$ChunkProgressListenerFactory");
        registerClass("net/minecraft/world/item/crafting/Ingredient$TagValue", wgCls + "$IngredientTagValue");
        registerClass("net/minecraft/network/protocol/game/DebugPackets", wgCls + "$DebugPackets");
        registerClass("net/minecraft/world/level/levelgen/synth/ImprovedNoise", wgCls + "$LegacyImprovedNoise");
        registerClass("net/minecraft/world/level/levelgen/synth/PerlinNoise", wgCls + "$LegacyPerlinNoise");
        registerClass("net/minecraft/world/level/levelgen/synth/BlendedNoise", wgCls + "$LegacyBlendedNoise");
        String ingredientCls = "net/minecraft/world/item/crafting/Ingredient";
        String stackCls = "net/minecraft/world/item/ItemStack";
        registerMethod(
                ingredientCls, "of", "(L" + stackCls + ";)L" + ingredientCls + ";",
                Opcodes.INVOKESTATIC, wgCls, "ingredientOf",
                "(L" + stackCls + ";)L" + ingredientCls + ";", false
        );
        registerMethod(
                ingredientCls, "of", "([L" + stackCls + ";)L" + ingredientCls + ";",
                Opcodes.INVOKESTATIC, wgCls, "ingredientOf",
                "([L" + stackCls + ";)L" + ingredientCls + ";", false
        );
        registerMethod(
                "net/minecraft/world/entity/MobCategory", "create",
                "(Ljava/lang/String;Ljava/lang/String;IZZI)Lnet/minecraft/world/entity/MobCategory;",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/fabric/LegacyFabricApiBridge", "createMobCategory",
                "(Ljava/lang/String;Ljava/lang/String;IZZI)Lnet/minecraft/world/entity/MobCategory;",
                false
        );
        registerMethod(
                "net/minecraft/world/item/Rarity", "create",
                "(Ljava/lang/String;Lnet/minecraft/ChatFormatting;)Lnet/minecraft/world/item/Rarity;",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/fabric/LegacyFabricApiBridge", "createRarity",
                "(Ljava/lang/String;Lnet/minecraft/ChatFormatting;)Lnet/minecraft/world/item/Rarity;",
                false
        );
        registerMethod(
                "net/minecraft/world/item/Rarity", "create",
                "(Ljava/lang/String;Ljava/util/function/UnaryOperator;)Lnet/minecraft/world/item/Rarity;",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/fabric/LegacyFabricApiBridge", "createRarity",
                "(Ljava/lang/String;Ljava/util/function/UnaryOperator;)Lnet/minecraft/world/item/Rarity;",
                false
        );
    }

    private void registerForgeAndNeoForgeExtendedShims() {
        String forgePkg = "io/github/mcbridge/shim/forge/";
        String modBus = forgePkg + "LegacyModBusEventsBridge";
        registerClass("net/neoforged/bus/api/Event", modBus + "$Event");
        registerClass("net/minecraftforge/eventbus/api/Event", modBus + "$Event");
        registerClass("net/neoforged/bus/api/ICancellableEvent", modBus + "$ICancellableEvent");
        registerClass("net/neoforged/bus/api/EventPriority", modBus + "$EventPriority");
        registerClass("net/minecraftforge/eventbus/api/EventPriority", modBus + "$EventPriority");
        for (String name : new String[]{
                "BuildCreativeModeTabContentsEvent",
                "ItemAttributeModifierEvent",
                "DefaultDataComponentsBoundEvent",
                "ModMismatchEvent", "ModMismatchEvent$MismatchedVersionInfo"
        }) {
            registerClass("net/neoforged/neoforge/event/" + name, modBus + "$" + name);
        }
        registerClass("net/neoforged/fml/event/lifecycle/FMLConstructModEvent", modBus + "$FMLConstructModEvent");
        registerClass("net/neoforged/neoforge/event/entity/EntityAttributeCreationEvent", modBus + "$EntityAttributeCreationEvent");
        registerClass("net/neoforged/neoforge/event/entity/EntityAttributeModificationEvent", modBus + "$EntityAttributeModificationEvent");
        registerClass("net/neoforged/neoforge/event/BlockEntityTypeAddBlocksEvent", modBus + "$BlockEntityTypeAddBlocksEvent");
        registerClass("net/neoforged/neoforge/event/entity/RegisterSpawnPlacementsEvent", modBus + "$RegisterSpawnPlacementsEvent");
        registerClass("net/neoforged/neoforge/event/entity/RegisterSpawnPlacementsEvent$Operation", modBus + "$RegisterSpawnPlacementsEvent$Operation");
        registerClass("net/neoforged/neoforge/event/brewing/RegisterBrewingRecipesEvent", modBus + "$RegisterBrewingRecipesEvent");
        registerClass("net/neoforged/neoforge/network/event/RegisterPayloadHandlersEvent", modBus + "$RegisterPayloadHandlersEvent");
        registerClass("net/neoforged/neoforge/network/handling/IPayloadHandler", modBus + "$IPayloadHandler");
        registerClass("net/neoforged/neoforge/network/registration/PayloadRegistrar", modBus + "$PayloadRegistrar");
        registerClass("net/neoforged/neoforge/registries/NewRegistryEvent", modBus + "$NewRegistryEvent");
        registerClass("net/neoforged/neoforge/registries/DataPackRegistryEvent$NewRegistry", modBus + "$DataPackRegistryEvent$NewRegistry");
        registerClass("net/neoforged/neoforge/registries/RegisterEvent", modBus + "$RegisterEvent");
        registerClass("net/neoforged/neoforge/registries/RegisterEvent$RegisterHelper", modBus + "$RegisterEvent$RegisterHelper");
        registerClass("net/neoforged/neoforge/registries/RegistryBuilder", modBus + "$RegistryBuilder");
        registerClass("net/neoforged/neoforge/capabilities/RegisterCapabilitiesEvent", modBus + "$RegisterCapabilitiesEvent");
        registerClass("net/neoforged/neoforge/registries/datamaps/RegisterDataMapTypesEvent", modBus + "$RegisterDataMapTypesEvent");
        registerClass("net/neoforged/neoforge/server/permission/events/PermissionGatherEvent$Nodes", modBus + "$PermissionGatherEvent$Nodes");
        registerClass("net/neoforged/neoforge/event/RegisterTooltipAppendersEvent", modBus + "$RegisterTooltipAppendersEvent");
        registerClass("net/neoforged/neoforge/data/event/GatherDataEvent", modBus + "$GatherDataEvent");
        registerClass("net/neoforged/neoforge/data/event/GatherDataEvent$Client", modBus + "$GatherDataEvent$Client");
        registerClass("net/neoforged/neoforge/event/DefaultDataComponentsBoundEvent", modBus + "$DefaultDataComponentsBoundEvent");
        registerClass("net/neoforged/neoforge/event/ModifyDefaultComponentsEvent", modBus + "$ModifyDefaultComponentsEvent");
        registerClass("net/minecraftforge/eventbus/api/Event$Result", modBus + "$Event$Result");
        registerClass("net/neoforged/bus/api/Event$Result", modBus + "$Event$Result");
        registerClass("net/minecraftforge/event/BuildCreativeModeTabContentsEvent", modBus + "$BuildCreativeModeTabContentsEvent");
        registerClass("net/minecraftforge/event/entity/EntityAttributeCreationEvent", modBus + "$EntityAttributeCreationEvent");
        registerClass("net/minecraftforge/event/entity/EntityAttributeModificationEvent", modBus + "$EntityAttributeModificationEvent");
        registerClass("net/minecraftforge/event/entity/SpawnPlacementRegisterEvent", modBus + "$RegisterSpawnPlacementsEvent");
        registerClass("net/minecraftforge/event/entity/SpawnPlacementRegisterEvent$Operation", modBus + "$RegisterSpawnPlacementsEvent$Operation");
        registerClass("net/minecraftforge/registries/NewRegistryEvent", modBus + "$NewRegistryEvent");
        registerClass("net/minecraftforge/registries/RegisterEvent", modBus + "$RegisterEvent");
        registerClass("net/minecraftforge/registries/RegisterEvent$RegisterHelper", modBus + "$RegisterEvent$RegisterHelper");
        registerClass("net/minecraftforge/registries/RegistryBuilder", modBus + "$RegistryBuilder");
        registerClass("net/minecraftforge/common/capabilities/RegisterCapabilitiesEvent", modBus + "$RegisterCapabilitiesEvent");
        registerClass("net/minecraftforge/data/event/GatherDataEvent", modBus + "$GatherDataEvent");
        registerClass("net/minecraftforge/data/event/GatherDataEvent$Client", modBus + "$GatherDataEvent$Client");
        registerClass("net/minecraftforge/event/AddPackFindersEvent", forgePkg + "LegacyCapabilitiesAndRegistryBridge$AddPackFindersEvent");

        String gameEvt = forgePkg + "LegacyGameplayEventsBridge";
        String[][] gameplayMappings = {
                {"event/entity/EntityEvent", "EntityEvent"},
                {"event/entity/EntityEvent$Size", "EntityEvent$Size"},
                {"event/entity/EntityJoinLevelEvent", "EntityJoinLevelEvent"},
                {"event/entity/EntityLeaveLevelEvent", "EntityLeaveLevelEvent"},
                {"event/entity/EntityMountEvent", "EntityMountEvent"},
                {"event/entity/EntityTeleportEvent", "EntityTeleportEvent"},
                {"event/entity/EntityTeleportEvent$EnderEntity", "EntityTeleportEvent$EnderEntity"},
                {"event/entity/ProjectileImpactEvent", "ProjectileImpactEvent"},
                {"event/entity/EntityInvulnerabilityCheckEvent", "EntityInvulnerabilityCheckEvent"},
                {"event/entity/living/LivingEvent", "LivingEvent"},
                {"event/entity/living/LivingEvent$LivingTickEvent", "LivingEvent$LivingTickEvent"},
                {"event/entity/living/LivingEvent$LivingJumpEvent", "LivingEvent$LivingJumpEvent"},
                {"event/entity/living/LivingEvent$LivingVisibilityEvent", "LivingEvent$LivingVisibilityEvent"},
                {"event/entity/living/LivingIncomingDamageEvent", "LivingIncomingDamageEvent"},
                {"event/entity/living/LivingDamageEvent", "LivingDamageEvent"},
                {"event/entity/living/LivingDamageEvent$Pre", "LivingDamageEvent$Pre"},
                {"event/entity/living/LivingDamageEvent$Post", "LivingDamageEvent$Post"},
                {"common/damagesource/DamageContainer", "DamageContainer"},
                {"common/damagesource/DamageContainer$Reduction", "DamageContainer$Reduction"},
                {"common/damagesource/IReductionFunction", "IReductionFunction"},
                {"common/damagesource/IDeathMessageProvider", "IDeathMessageProvider"},
                {"event/entity/living/LivingDeathEvent", "LivingDeathEvent"},
                {"event/entity/living/LivingKnockBackEvent", "LivingKnockBackEvent"},
                {"event/entity/living/LivingFallEvent", "LivingFallEvent"},
                {"event/entity/living/LivingChangeTargetEvent", "LivingChangeTargetEvent"},
                {"event/entity/living/LivingEquipmentChangeEvent", "LivingEquipmentChangeEvent"},
                {"event/entity/living/LivingConversionEvent$Post", "LivingConversionEvent$Post"},
                {"event/entity/living/LivingEntityUseItemEvent", "LivingEntityUseItemEvent"},
                {"event/entity/living/LivingEntityUseItemEvent$Start", "LivingEntityUseItemEvent$Start"},
                {"event/entity/living/LivingEntityUseItemEvent$Finish", "LivingEntityUseItemEvent$Finish"},
                {"event/entity/living/MobEffectEvent", "MobEffectEvent"},
                {"event/entity/living/MobEffectEvent$Added", "MobEffectEvent$Added"},
                {"event/entity/living/MobEffectEvent$Applicable", "MobEffectEvent$Applicable"},
                {"event/entity/living/MobEffectEvent$Applicable$Result", "MobEffectEvent$Applicable$Result"},
                {"event/entity/living/MobEffectEvent$Expired", "MobEffectEvent$Expired"},
                {"event/entity/living/MobEffectEvent$Remove", "MobEffectEvent$Remove"},
                {"event/entity/living/FinalizeSpawnEvent", "FinalizeSpawnEvent"},
                {"event/entity/living/MobSpawnEvent$SpawnPlacementCheck", "MobSpawnEvent$SpawnPlacementCheck"},
                {"event/entity/living/ArmorHurtEvent", "ArmorHurtEvent"},
                {"event/entity/living/ArmorHurtEvent$ArmorEntry", "ArmorHurtEvent$ArmorEntry"},
                {"event/entity/player/PlayerEvent", "PlayerEvent"},
                {"event/entity/player/PlayerEvent$Clone", "PlayerEvent$Clone"},
                {"event/entity/player/PlayerEvent$ItemCraftedEvent", "PlayerEvent$ItemCraftedEvent"},
                {"event/entity/player/PlayerEvent$PlayerLoggedInEvent", "PlayerEvent$PlayerLoggedInEvent"},
                {"event/entity/player/PlayerEvent$PlayerLoggedOutEvent", "PlayerEvent$PlayerLoggedOutEvent"},
                {"event/entity/player/PlayerEvent$PlayerRespawnEvent", "PlayerEvent$PlayerRespawnEvent"},
                {"event/entity/player/PlayerEvent$PlayerChangeGameModeEvent", "PlayerEvent$PlayerChangeGameModeEvent"},
                {"event/entity/player/PlayerEvent$HarvestCheck", "PlayerEvent$HarvestCheck"},
                {"event/entity/player/PlayerEvent$BreakSpeed", "PlayerEvent$BreakSpeed"},
                {"event/entity/player/AttackEntityEvent", "AttackEntityEvent"},
                {"event/entity/player/CriticalHitEvent", "CriticalHitEvent"},
                {"event/entity/player/PlayerInteractEvent", "PlayerInteractEvent"},
                {"event/entity/player/PlayerInteractEvent$EntityInteract", "PlayerInteractEvent$EntityInteract"},
                {"event/entity/player/PlayerInteractEvent$EntityInteractSpecific", "PlayerInteractEvent$EntityInteractSpecific"},
                {"event/entity/player/PlayerInteractEvent$LeftClickBlock", "PlayerInteractEvent$LeftClickBlock"},
                {"event/entity/player/PlayerInteractEvent$LeftClickEmpty", "PlayerInteractEvent$LeftClickEmpty"},
                {"event/entity/player/PlayerInteractEvent$RightClickBlock", "PlayerInteractEvent$RightClickBlock"},
                {"event/entity/player/PlayerInteractEvent$RightClickItem", "PlayerInteractEvent$RightClickItem"},
                {"event/entity/player/PlayerContainerEvent$Open", "PlayerContainerEvent$Open"},
                {"event/entity/player/PlayerWakeUpEvent", "PlayerWakeUpEvent"},
                {"event/entity/player/PlayerFlyableFallEvent", "PlayerFlyableFallEvent"},
                {"event/entity/player/CanContinueSleepingEvent", "CanContinueSleepingEvent"},
                {"event/entity/player/CanPlayerSleepEvent", "CanPlayerSleepEvent"},
                {"event/entity/player/PlayerSpawnPhantomsEvent", "PlayerSpawnPhantomsEvent"},
                {"event/entity/player/PlayerSpawnPhantomsEvent$Result", "PlayerSpawnPhantomsEvent$Result"},
                {"event/entity/player/ItemEntityPickupEvent$Pre", "ItemEntityPickupEvent$Pre"},
                {"event/entity/player/ItemTooltipEvent", "ItemTooltipEvent"},
                {"event/entity/player/AdvancementEvent$AdvancementEarnEvent", "AdvancementEvent$AdvancementEarnEvent"},
                {"event/level/BlockEvent", "BlockEvent"},
                {"event/level/BlockEvent$EntityPlaceEvent", "BlockEvent$EntityPlaceEvent"},
                {"event/level/BlockEvent$EntityMultiPlaceEvent", "BlockEvent$EntityMultiPlaceEvent"},
                {"event/level/block/BreakBlockEvent", "BreakBlockEvent"},
                {"event/level/ExplosionEvent$Detonate", "ExplosionEvent$Detonate"},
                {"event/level/GameRuleChangedEvent", "GameRuleChangedEvent"},
                {"event/level/LevelEvent$Load", "LevelEvent$Load"},
                {"event/level/LevelEvent$Unload", "LevelEvent$Unload"},
                {"event/level/LevelEvent$PotentialSpawns", "LevelEvent$PotentialSpawns"},
                {"event/level/SleepFinishedTimeEvent", "SleepFinishedTimeEvent"},
                {"event/AnvilUpdateEvent", "AnvilUpdateEvent"},
                {"event/GrindstoneEvent$OnPlaceItem", "GrindstoneEvent$OnPlaceItem"},
                {"event/GrindstoneEvent$OnTakeItem", "GrindstoneEvent$OnTakeItem"},
                {"event/tick/PlayerTickEvent", "PlayerTickEvent"},
                {"event/tick/PlayerTickEvent$Pre", "PlayerTickEvent$Pre"},
                {"event/tick/PlayerTickEvent$Post", "PlayerTickEvent$Post"},
                {"event/tick/ServerTickEvent$Pre", "ServerTickEvent$Pre"},
                {"event/tick/ServerTickEvent$Post", "ServerTickEvent$Post"},
                {"event/tick/EntityTickEvent$Post", "EntityTickEvent$Post"},
                {"event/tick/LevelTickEvent$Post", "LevelTickEvent$Post"},
                {"event/server/ServerLifecycleEvent", "ServerLifecycleEvent"},
                {"event/server/ServerAboutToStartEvent", "ServerAboutToStartEvent"},
                {"event/server/ServerStartingEvent", "ServerStartingEvent"},
                {"event/server/ServerStartedEvent", "ServerStartedEvent"},
                {"event/server/ServerStoppingEvent", "ServerStoppingEvent"},
                {"event/server/ServerStoppedEvent", "ServerStoppedEvent"},
                {"event/OnDatapackSyncEvent", "OnDatapackSyncEvent"},
                {"event/TagsUpdatedEvent", "TagsUpdatedEvent"},
                {"event/AddReloadListenerEvent", "AddReloadListenerEvent"},
                {"event/AddServerReloadListenersEvent", "AddServerReloadListenersEvent"},
                {"event/RegisterCommandsEvent", "RegisterCommandsEvent"},
                {"event/entity/player/PlayerEvent$NameFormat", "NameFormat"},
                {"event/entity/player/PlayerEvent$PlayerChangedDimensionEvent", "PlayerChangedDimensionEvent"},
                {"event/entity/living/AnimalTameEvent", "AnimalTameEvent"},
                {"event/level/BlockEvent$BreakEvent", "BreakEvent"},
                {"event/level/ChunkEvent$Load", "ChunkEvent$Load"},
                {"event/level/ChunkEvent$Unload", "ChunkEvent$Unload"},
                {"event/village/VillagerTradesEvent", "VillagerTradesEvent"}
        };
        for (String[] pair : gameplayMappings) {
            registerClass("net/neoforged/neoforge/" + pair[0], gameEvt + "$" + pair[1]);
            registerClass("net/minecraftforge/" + pair[0], gameEvt + "$" + pair[1]);
        }
        registerClass("net/neoforged/neoforge/event/entity/player/PlayerInteractEvent$RightClickEmpty", gameEvt + "$PlayerInteractEvent$RightClickEmpty");
        registerClass("net/minecraftforge/event/entity/player/PlayerInteractEvent$RightClickEmpty", gameEvt + "$PlayerInteractEvent$RightClickEmpty");
        registerClass("net/neoforged/neoforge/event/furnace/FurnaceFuelBurnTimeEvent", gameEvt + "$FurnaceFuelBurnTimeEvent");
        registerClass("net/minecraftforge/event/furnace/FurnaceFuelBurnTimeEvent", gameEvt + "$FurnaceFuelBurnTimeEvent");
        registerClass("net/neoforged/neoforge/event/entity/living/MobSpawnEvent$SpawnPlacementCheck$Result", gameEvt + "$MobSpawnEvent$SpawnPlacementCheck$Result");
        registerClass("net/minecraftforge/event/entity/living/MobSpawnEvent$SpawnPlacementCheck$Result", gameEvt + "$MobSpawnEvent$SpawnPlacementCheck$Result");
        registerClass("net/minecraftforge/event/entity/living/MobSpawnEvent$FinalizeSpawn", gameEvt + "$MobSpawnEvent$FinalizeSpawn");
        registerClass("net/minecraftforge/event/entity/living/MobSpawnEvent$AllowDespawn", gameEvt + "$MobSpawnEvent$AllowDespawn");
        registerClass("net/minecraftforge/event/entity/living/LivingHurtEvent", gameEvt + "$LivingHurtEvent");
        registerClass("net/minecraftforge/event/entity/living/LivingAttackEvent", gameEvt + "$LivingAttackEvent");
        registerClass("net/minecraftforge/event/entity/living/LivingHealEvent", gameEvt + "$LivingHealEvent");
        registerClass("net/minecraftforge/event/entity/living/LivingDropsEvent", gameEvt + "$LivingDropsEvent");
        registerClass("net/minecraftforge/event/entity/living/LootingLevelEvent", gameEvt + "$LootingLevelEvent");
        registerClass("net/minecraftforge/event/entity/player/ItemFishedEvent", gameEvt + "$ItemFishedEvent");
        registerClass("net/minecraftforge/event/entity/item/ItemExpireEvent", gameEvt + "$ItemExpireEvent");
        registerClass("net/minecraftforge/event/entity/EntityStruckByLightningEvent", gameEvt + "$EntityStruckByLightningEvent");
        registerClass("net/minecraftforge/event/VanillaGameEvent", gameEvt + "$VanillaGameEvent");
        registerClass("net/minecraftforge/event/AttachCapabilitiesEvent", gameEvt + "$AttachCapabilitiesEvent");
        registerClass("net/minecraftforge/event/TickEvent", gameEvt + "$TickEvent");
        registerClass("net/minecraftforge/event/TickEvent$Phase", gameEvt + "$TickEvent$Phase");
        registerClass("net/minecraftforge/event/TickEvent$Type", gameEvt + "$TickEvent$Type");
        registerClass("net/minecraftforge/event/TickEvent$ClientTickEvent", gameEvt + "$TickEvent$ClientTickEvent");
        registerClass("net/minecraftforge/event/TickEvent$ServerTickEvent", gameEvt + "$TickEvent$ServerTickEvent");
        registerClass("net/minecraftforge/event/TickEvent$LevelTickEvent", gameEvt + "$TickEvent$LevelTickEvent");
        registerClass("net/minecraftforge/event/TickEvent$PlayerTickEvent", gameEvt + "$TickEvent$PlayerTickEvent");
        registerClass("net/minecraftforge/event/village/WandererTradesEvent", gameEvt + "$VillagerTradesEvent");

        String cliEvt = forgePkg + "LegacyClientEventsBridge";
        String[][] clientEvtMappings = {
                {"ClientTickEvent", "ClientTickEvent"}, {"ClientTickEvent$Pre", "ClientTickEvent$Pre"}, {"ClientTickEvent$Post", "ClientTickEvent$Post"},
                {"MovementInputUpdateEvent", "MovementInputUpdateEvent"},
                {"CalculateDetachedCameraDistanceEvent", "CalculateDetachedCameraDistanceEvent"},
                {"CalculatePlayerTurnEvent", "CalculatePlayerTurnEvent"},
                {"ComputeFovModifierEvent", "ComputeFovModifierEvent"},
                {"CustomizeGuiOverlayEvent$BossEventProgress", "CustomizeGuiOverlayEvent$BossEventProgress"},
                {"EntityRenderersEvent$RegisterLayerDefinitions", "EntityRenderersEvent$RegisterLayerDefinitions"},
                {"EntityRenderersEvent$RegisterRenderers", "EntityRenderersEvent$RegisterRenderers"},
                {"EntityRenderersEvent$AddLayers", "EntityRenderersEvent$AddLayers"},
                {"RegisterKeyMappingsEvent", "RegisterKeyMappingsEvent"},
                {"RegisterParticleProvidersEvent", "RegisterParticleProvidersEvent"},
                {"RegisterMenuScreensEvent", "RegisterMenuScreensEvent"},
                {"RegisterClientTooltipComponentFactoriesEvent", "RegisterClientTooltipComponentFactoriesEvent"},
                {"RegisterColorHandlersEvent$Item", "RegisterColorHandlersEvent$Item"},
                {"RegisterColorHandlersEvent$Block", "RegisterColorHandlersEvent$Block"},
                {"RegisterColorHandlersEvent$BlockTintSources", "RegisterColorHandlersEvent$BlockTintSources"},
                {"RegisterColorHandlersEvent$ItemTintSources", "RegisterColorHandlersEvent$ItemTintSources"},
                {"RegisterGuiLayersEvent", "RegisterGuiLayersEvent"},
                {"RegisterItemDecorationsEvent", "RegisterItemDecorationsEvent"},
                {"RegisterRenderBuffersEvent", "RegisterRenderBuffersEvent"},
                {"RegisterRenderPipelinesEvent", "RegisterRenderPipelinesEvent"},
                {"RegisterItemModelsEvent", "RegisterItemModelsEvent"},
                {"RegisterBlockStateModels", "RegisterBlockStateModels"},
                {"RegisterConditionalItemModelPropertyEvent", "RegisterConditionalItemModelPropertyEvent"},
                {"RegisterRangeSelectItemModelPropertyEvent", "RegisterRangeSelectItemModelPropertyEvent"},
                {"RegisterSelectItemModelPropertyEvent", "RegisterSelectItemModelPropertyEvent"},
                {"RegisterSpecialModelRendererEvent", "RegisterSpecialModelRendererEvent"},
                {"RegisterTextureAtlasesEvent", "RegisterTextureAtlasesEvent"},
                {"RegisterDebugEntriesEvent", "RegisterDebugEntriesEvent"},
                {"RegisterDebugRenderersEvent", "RegisterDebugRenderersEvent"},
                {"RegisterFluidModelsEvent", "RegisterFluidModelsEvent"},
                {"RegisterCustomEnvironmentEffectRendererEvent", "RegisterCustomEnvironmentEffectRendererEvent"},
                {"RegisterPictureInPictureRenderersEvent", "RegisterPictureInPictureRenderersEvent"},
                {"RegisterRenderStateModifiersEvent", "RegisterRenderStateModifiersEvent"},
                {"AddClientReloadListenersEvent", "AddClientReloadListenersEvent"},
                {"RegisterClientReloadListenersEvent", "RegisterClientReloadListenersEvent"},
                {"ClientPlayerNetworkEvent$LoggingIn", "ClientPlayerNetworkEvent$LoggingIn"},
                {"ClientPlayerNetworkEvent$LoggingOut", "ClientPlayerNetworkEvent$LoggingOut"},
                {"ClientResourceLoadFinishedEvent", "ClientResourceLoadFinishedEvent"},
                {"RecipesReceivedEvent", "RecipesReceivedEvent"},
                {"ModelEvent$ModifyBakingResult", "ModelEvent$ModifyBakingResult"},
                {"ModelEvent$RegisterStandalone", "ModelEvent$RegisterStandalone"},
                {"InputEvent", "InputEvent"}, {"InputEvent$Key", "InputEvent$Key"},
                {"InputEvent$MouseButton$Pre", "InputEvent$MouseButton$Pre"}, {"InputEvent$MouseButton$Post", "InputEvent$MouseButton$Post"},
                {"RenderLevelStageEvent", "RenderLevelStageEvent"}, {"RenderLevelStageEvent$Stage", "RenderLevelStageEvent$Stage"},
                {"RenderLevelStageEvent$AfterWeather", "RenderLevelStageEvent$AfterWeather"},
                {"RenderLevelStageEvent$AfterOpaqueFeatures", "RenderLevelStageEvent$AfterOpaqueFeatures"},
                {"RenderLivingEvent", "RenderLivingEvent"}, {"RenderLivingEvent$Pre", "RenderLivingEvent$Pre"}, {"RenderLivingEvent$Post", "RenderLivingEvent$Post"},
                {"RenderPlayerEvent$Pre", "RenderPlayerEvent$Pre"},
                {"RenderArmEvent", "RenderArmEvent"}, {"RenderHandEvent", "RenderHandEvent"}, {"RenderNameTagEvent", "RenderNameTagEvent"},
                {"RenderFrameEvent$Pre", "RenderFrameEvent$Pre"}, {"RenderFrameEvent$Post", "RenderFrameEvent$Post"},
                {"RenderGuiEvent$Pre", "RenderGuiEvent$Pre"},
                {"RenderGuiLayerEvent$Pre", "RenderGuiLayerEvent$Pre"}, {"RenderGuiLayerEvent$Post", "RenderGuiLayerEvent$Post"},
                {"ExtractLevelRenderStateEvent", "ExtractLevelRenderStateEvent"},
                {"ExtractBlockOutlineRenderStateEvent", "ExtractBlockOutlineRenderStateEvent"},
                {"SubmitCustomGeometryEvent", "SubmitCustomGeometryEvent"},
                {"ViewportEvent$ComputeCameraAngles", "ViewportEvent$ComputeCameraAngles"},
                {"ViewportEvent$ComputeFogColor", "ViewportEvent$ComputeFogColor"},
                {"ViewportEvent$ComputeFov", "ViewportEvent$ComputeFov"},
                {"ViewportEvent$RenderFog", "ViewportEvent$RenderFog"},
                {"ScreenEvent$Closing", "ScreenEvent$Closing"},
                {"ScreenEvent$Opening", "ScreenEvent$Opening"},
                {"ScreenEvent$MouseButtonPressed$Pre", "ScreenEvent$MouseButtonPressed$Pre"},
                {"ScreenEvent$Init$Post", "ScreenEvent$Init$Post"},
                {"ScreenEvent$Render$Post", "ScreenEvent$Render$Post"},
                {"RegisterClientCommandsEvent", "RegisterClientCommandsEvent"},
                {"RegisterShadersEvent", "RegisterShadersEvent"},
                {"InputEvent$InteractionKeyMappingTriggered", "InteractionKeyMappingTriggered"},
                {"GatherEffectScreenTooltipsEvent", "GatherEffectScreenTooltipsEvent"}
        };
        for (String[] pair : clientEvtMappings) {
            registerClass("net/neoforged/neoforge/client/event/" + pair[0], cliEvt + "$" + pair[1]);
            registerClass("net/minecraftforge/client/event/" + pair[0], cliEvt + "$" + pair[1]);
        }
        registerClass("net/neoforged/neoforge/client/event/RenderFrameEvent", cliEvt + "$RenderFrameEvent");
        registerClass("net/neoforged/neoforge/client/event/ModelEvent$RegisterAdditional", cliEvt + "$ModelEvent$RegisterAdditional");
        registerClass("net/minecraftforge/client/event/ModelEvent$RegisterAdditional", cliEvt + "$ModelEvent$RegisterAdditional");
        registerClass("net/minecraftforge/client/event/RenderHighlightEvent", cliEvt + "$RenderHighlightEvent");
        registerClass("net/minecraftforge/client/event/RenderHighlightEvent$Block", cliEvt + "$RenderHighlightEvent$Block");
        registerClass("net/minecraftforge/client/event/RenderGuiOverlayEvent", cliEvt + "$RenderGuiOverlayEvent");
        registerClass("net/minecraftforge/client/event/RenderGuiOverlayEvent$Pre", cliEvt + "$RenderGuiOverlayEvent$Pre");
        registerClass("net/minecraftforge/client/event/RenderGuiOverlayEvent$Post", cliEvt + "$RenderGuiOverlayEvent$Post");
        registerClass("net/minecraftforge/client/event/RenderPlayerEvent$Post", cliEvt + "$RenderPlayerEvent$Post");
        registerClass("net/minecraftforge/client/event/ScreenEvent$Init", cliEvt + "$ScreenEvent$Init");
        registerClass("net/minecraftforge/client/event/ScreenEvent$Render", cliEvt + "$ScreenEvent$Render");
        registerClass("net/minecraftforge/client/event/ScreenEvent$KeyPressed", cliEvt + "$ScreenEvent$KeyPressed");
        registerClass("net/minecraftforge/client/event/ScreenEvent$KeyPressed$Pre", cliEvt + "$ScreenEvent$KeyPressed$Pre");
        registerClass("net/minecraftforge/client/event/RenderTooltipEvent", cliEvt + "$RenderTooltipEvent");
        registerClass("net/minecraftforge/client/event/RenderTooltipEvent$Color", cliEvt + "$RenderTooltipEvent$Color");
        registerClass("net/neoforged/neoforge/client/gui/map/RegisterMapDecorationRenderersEvent", cliEvt + "$RegisterMapDecorationRenderersEvent");
        registerClass("net/neoforged/neoforge/client/extensions/common/RegisterClientExtensionsEvent", cliEvt + "$RegisterClientExtensionsEvent");
        registerClass("net/neoforged/neoforge/client/renderstate/RegisterRenderStateModifiersEvent", cliEvt + "$RegisterRenderStateModifiersEvent");

        String cap = forgePkg + "LegacyCapabilitiesAndRegistryBridge";
        String[][] capMappings = {
                {"attachment/IAttachmentHolder", "IAttachmentHolder"},
                {"attachment/IAttachmentSerializer", "IAttachmentSerializer"},
                {"attachment/IAttachmentCopyHandler", "IAttachmentCopyHandler"},
                {"attachment/AttachmentSyncHandler", "AttachmentSyncHandler"},
                {"attachment/AttachmentType", "AttachmentType"},
                {"attachment/AttachmentType$Builder", "AttachmentType$Builder"},
                {"capabilities/BlockCapability", "BlockCapability"},
                {"capabilities/ItemCapability", "ItemCapability"},
                {"capabilities/EntityCapability", "EntityCapability"},
                {"capabilities/BlockCapabilityCache", "BlockCapabilityCache"},
                {"capabilities/ICapabilityProvider", "ICapabilityProvider"},
                {"capabilities/IBlockCapabilityProvider", "IBlockCapabilityProvider"},
                {"capabilities/Capabilities$ItemHandler", "Capabilities$ItemHandler"},
                {"capabilities/Capabilities$Item", "Capabilities$Item"},
                {"capabilities/Capabilities$Fluid", "Capabilities$Fluid"},
                {"items/IItemHandler", "IItemHandler"},
                {"items/IItemHandlerModifiable", "IItemHandlerModifiable"},
                {"items/wrapper/InvWrapper", "InvWrapper"},
                {"transfer/ResourceHandler", "ResourceHandler"},
                {"transfer/CombinedResourceHandler", "CombinedResourceHandler"},
                {"transfer/DelegatingResourceHandler", "DelegatingResourceHandler"},
                {"transfer/ItemAccessResourceHandler", "ItemAccessResourceHandler"},
                {"transfer/ResourceHandlerUtil", "ResourceHandlerUtil"},
                {"transfer/TransferPreconditions", "TransferPreconditions"},
                {"transfer/access/ItemAccess", "ItemAccess"},
                {"transfer/resource/Resource", "Resource"},
                {"transfer/resource/ResourceStack", "ResourceStack"},
                {"transfer/item/ItemResource", "ItemResource"},
                {"transfer/item/ItemStacksResourceHandler", "ItemStacksResourceHandler"},
                {"transfer/item/PlayerInventoryWrapper", "PlayerInventoryWrapper"},
                {"transfer/item/VanillaContainerWrapper", "VanillaContainerWrapper"},
                {"transfer/fluid/FluidResource", "FluidResource"},
                {"transfer/fluid/FluidStacksResourceHandler", "FluidStacksResourceHandler"},
                {"transfer/fluid/ItemAccessFluidHandler", "ItemAccessFluidHandler"},
                {"transfer/fluid/FluidUtil", "FluidUtil"},
                {"transfer/transaction/Transaction", "Transaction"},
                {"transfer/transaction/TransactionContext", "TransactionContext"},
                {"transfer/transaction/SnapshotJournal", "SnapshotJournal"},
                {"fluids/FluidStack", "FluidStack"},
                {"fluids/FluidStackTemplate", "FluidStackTemplate"},
                {"fluids/FluidType", "FluidType"},
                {"fluids/FluidType$Properties", "FluidType$Properties"},
                {"fluids/BaseFlowingFluid", "BaseFlowingFluid"},
                {"fluids/BaseFlowingFluid$Source", "BaseFlowingFluid$Source"},
                {"fluids/BaseFlowingFluid$Flowing", "BaseFlowingFluid$Flowing"},
                {"fluids/BaseFlowingFluid$Properties", "BaseFlowingFluid$Properties"},
                {"fluids/FluidInteractionRegistry", "FluidInteractionRegistry"},
                {"fluids/FluidInteractionRegistry$HasFluidInteraction", "FluidInteractionRegistry$HasFluidInteraction"},
                {"fluids/FluidInteractionRegistry$InteractionInformation", "FluidInteractionRegistry$InteractionInformation"},
                {"fluids/SimpleFluidContent", "SimpleFluidContent"},
                {"fluids/InFluidPredicate", "InFluidPredicate"},
                {"registries/NeoForgeRegistries", "NeoForgeRegistries"},
                {"registries/NeoForgeRegistries$Keys", "NeoForgeRegistries$Keys"},
                {"registries/RegistryManager", "RegistryManager"},
                {"registries/datamaps/DataMapType", "DataMapType"},
                {"registries/datamaps/DataMapType$Builder", "DataMapType$Builder"},
                {"registries/datamaps/builtin/NeoForgeDataMaps", "NeoForgeDataMaps"},
                {"registries/callback/BakeCallback", "BakeCallback"},
                {"registries/callback/RegistryCallback", "RegistryCallback"},
                {"common/Tags$Blocks", "Tags$Blocks"},
                {"common/Tags$Items", "Tags$Items"},
                {"common/Tags$Biomes", "Tags$Biomes"},
                {"common/Tags$EntityTypes", "Tags$EntityTypes"},
                {"common/Tags$Enchantments", "Tags$Enchantments"},
                {"network/codec/NeoForgeStreamCodecs", "NeoForgeStreamCodecs"},
                {"network/IContainerFactory", "IContainerFactory"},
                {"common/extensions/IMenuTypeExtension", "IMenuTypeExtensionHelper"},
                {"common/extensions/IItemExtension", "IItemExtension"},
                {"common/extensions/IOwnedSpawner", "IOwnedSpawner"},
                {"common/ItemAbility", "ItemAbility"},
                {"common/ItemAbilities", "ItemAbilities"},
                {"common/SoundAction", "SoundAction"},
                {"common/SoundActions", "SoundActions"},
                {"common/SimpleTier", "SimpleTier"},
                {"common/DeferredSpawnEggItem", "DeferredSpawnEggItem"},
                {"entity/PartEntity", "PartEntity"},
                {"common/world/PieceBeardifierModifier", "PieceBeardifierModifier"},
                {"common/CommonHooks", "CommonHooks"},
                {"common/NeoForgeMod", "NeoForgeMod"},
                {"common/util/TriState", "TriState"},
                {"common/util/Lazy", "Lazy"},
                {"common/util/BlockSnapshot", "BlockSnapshot"},
                {"common/util/ConcatenatedListView", "ConcatenatedListView"},
                {"common/util/DeferredSoundType", "DeferredSoundType"},
                {"common/util/FakePlayer", "FakePlayer"},
                {"common/util/FakePlayerFactory", "FakePlayerFactory"},
                {"common/util/RecipeMatcher", "RecipeMatcher"},
                {"common/util/ClockAdjustment", "ClockAdjustment"},
                {"common/util/ClockAdjustment$Marker", "ClockAdjustment$Marker"},
                {"common/util/ValueIOSerializable", "ValueIOSerializable"},
                {"common/util/AttributeTooltipContext", "AttributeTooltipContext"},
                {"common/util/AttributeUtil", "AttributeUtil"},
                {"common/world/AuxiliaryLightManager", "AuxiliaryLightManager"},
                {"common/tooltip/TooltipAppender", "TooltipAppender"},
                {"common/TranslatableEnum", "TranslatableEnum"},
                {"common/loot/LootModifier", "LootModifier"},
                {"common/loot/LootTableIdCondition", "LootTableIdCondition"},
                {"common/loot/LootTableIdCondition$Builder", "LootTableIdCondition$Builder"},
                {"common/conditions/ICondition", "ICondition"},
                {"common/conditions/ICondition$IContext", "ICondition$IContext"},
                {"common/conditions/ConditionalOps", "ConditionalOps"},
                {"common/conditions/ModLoadedCondition", "ModLoadedCondition"},
                {"common/conditions/NotCondition", "NotCondition"},
                {"common/crafting/DataComponentIngredient", "DataComponentIngredient"},
                {"common/crafting/CompoundIngredient", "CompoundIngredient"},
                {"common/brewing/BrewingRecipe", "BrewingRecipe"},
                {"common/brewing/IBrewingRecipe", "IBrewingRecipe"},
                {"common/world/BiomeModifiers$AddFeaturesBiomeModifier", "BiomeModifiers$AddFeaturesBiomeModifier"},
                {"common/world/BiomeModifiers$AddSpawnsBiomeModifier", "BiomeModifiers$AddSpawnsBiomeModifier"},
                {"common/world/BiomeSpecialEffectsBuilder", "BiomeSpecialEffectsBuilder"},
                {"server/permission/PermissionAPI", "PermissionAPI"},
                {"server/permission/nodes/PermissionNode", "PermissionNode"},
                {"server/permission/nodes/PermissionNode$PermissionResolver", "PermissionNode$PermissionResolver"},
                {"server/permission/nodes/PermissionType", "PermissionType"},
                {"server/permission/nodes/PermissionTypes", "PermissionTypes"},
                {"server/permission/nodes/PermissionDynamicContext", "PermissionDynamicContext"},
                {"server/permission/nodes/PermissionDynamicContextKey", "PermissionDynamicContextKey"},
                {"common/data/ExistingFileHelper", "ExistingFileHelper"},
                {"common/data/DatapackBuiltinEntriesProvider", "DatapackBuiltinEntriesProvider"},
                {"common/data/BlockTagsProvider", "BlockTagsProvider"},
                {"common/data/ItemTagsProvider", "ItemTagsProvider"},
                {"client/model/generators/BlockStateProvider", "BlockStateProvider"},
                {"client/model/generators/ItemModelProvider", "ItemModelProvider"},
                {"common/data/AdvancementProvider", "AdvancementProvider"},
                {"common/data/AdvancementProvider$AdvancementGenerator", "AdvancementProvider$AdvancementGenerator"},
                {"common/data/DataMapProvider", "DataMapProvider"},
                {"common/data/DataMapProvider$Builder", "DataMapProvider$Builder"},
                {"client/model/generators/ModelFile$UncheckedModelFile", "ModelFile$UncheckedModelFile"},
                {"client/model/generators/ModelFile$ExistingModelFile", "ModelFile$ExistingModelFile"},
                {"client/model/generators/ModelFile", "ModelFile"},
                {"client/model/generators/ModelBuilder", "ModelBuilder"},
                {"client/model/generators/BlockModelBuilder", "BlockModelBuilder"},
                {"client/model/generators/BlockModelProvider", "BlockModelProvider"},
                {"client/model/generators/ItemModelBuilder", "ItemModelBuilder"},
                {"client/model/generators/ItemModelBuilder$OverrideBuilder", "ItemModelBuilder$OverrideBuilder"},
                {"client/model/generators/ConfiguredModel$Builder", "ConfiguredModel$Builder"},
                {"client/model/generators/MultiPartBlockStateBuilder", "MultiPartBlockStateBuilder"},
                {"client/model/generators/MultiPartBlockStateBuilder$PartBuilder", "MultiPartBlockStateBuilder$PartBuilder"},
                {"client/model/generators/VariantBlockStateBuilder", "VariantBlockStateBuilder"},
                {"client/model/generators/VariantBlockStateBuilder$PartialBlockstate", "VariantBlockStateBuilder$PartialBlockstate"},
                {"client/model/generators/template/ExtendedModelTemplate", "ExtendedModelTemplate"},
                {"client/model/generators/template/ExtendedModelTemplateBuilder", "ExtendedModelTemplateBuilder"},
                {"client/data/ParticleDescriptionProvider", "ParticleDescriptionProvider"},
                {"common/data/BlockTagCopyingItemTagProvider", "BlockTagCopyingItemTagProvider"},
                {"common/data/GlobalLootModifierProvider", "GlobalLootModifierProvider"},
                {"common/data/SoundDefinition", "SoundDefinition"},
                {"common/data/SoundDefinition$Sound", "SoundDefinition$Sound"},
                {"common/data/SoundDefinition$SoundType", "SoundDefinition$SoundType"},
                {"common/data/SoundDefinitionsProvider", "SoundDefinitionsProvider"},
                {"common/extensions/ITagAppenderExtension", "ITagAppenderExtension"},
                {"common/extensions/IHolderExtension", "IHolderExtension"},
                {"common/extensions/IItemStackExtension", "IItemStackExtension"},
                {"common/MutableDataComponentHolder", "MutableDataComponentHolder"},
                {"common/loot/IGlobalLootModifier", "IGlobalLootModifier"},
                {"common/loot/AddTableLootModifier", "AddTableLootModifier"},
                {"common/world/chunk/RegisterTicketControllersEvent", "RegisterTicketControllersEvent"},
                {"common/world/chunk/TicketController", "TicketController"},
                {"registries/datamaps/builtin/Compostable", "Compostable"},
                {"registries/datamaps/builtin/Strippable", "Strippable"},
                {"registries/holdersets/AndHolderSet", "AndHolderSet"},
                {"registries/holdersets/NotHolderSet", "NotHolderSet"},
                {"transfer/item/WorldlyContainerWrapper", "WorldlyContainerWrapper"},
                {"event/AddPackFindersEvent", "AddPackFindersEvent"},
                {"network/registration/HandlerThread", "HandlerThread"},
                {"server/command/EnumArgument", "EnumArgument"},
                {"resource/ResourcePackLoader", "ResourcePackLoader"}
        };
        for (String[] pair : capMappings) {
            registerClass("net/neoforged/neoforge/" + pair[0], cap + "$" + pair[1]);
            registerClass("net/minecraftforge/" + pair[0], cap + "$" + pair[1]);
        }
        registerClass("net/neoforged/neoforge/common/util/INBTSerializable", cap + "$INBTSerializable");
        registerClass("net/neoforged/neoforge/items/ItemHandlerHelper", cap + "$ItemHandlerHelper");
        registerClass("net/neoforged/neoforge/common/world/BiomeModifier", cap + "$BiomeModifier");
        registerClass("net/neoforged/neoforge/common/world/BiomeModifier$Phase", cap + "$BiomeModifier$Phase");
        registerClass("net/neoforged/neoforge/common/world/ModifiableBiomeInfo", cap + "$ModifiableBiomeInfo");
        registerClass("net/neoforged/neoforge/common/world/ModifiableBiomeInfo$BiomeInfo", cap + "$ModifiableBiomeInfo$BiomeInfo");
        registerClass("net/neoforged/neoforge/common/world/ModifiableBiomeInfo$BiomeInfo$Builder", cap + "$ModifiableBiomeInfo$BiomeInfo$Builder");
        registerClass("net/neoforged/neoforge/common/world/MobSpawnSettingsBuilder", cap + "$MobSpawnSettingsBuilder");
        registerClass("net/neoforged/neoforge/common/world/BiomeGenerationSettingsBuilder", cap + "$BiomeGenerationSettingsBuilder");
        registerClass("net/neoforged/neoforge/common/world/StructureModifier", cap + "$StructureModifier");
        registerClass("net/neoforged/neoforge/common/world/StructureModifier$Phase", cap + "$StructureModifier$Phase");
        registerClass("net/neoforged/neoforge/common/world/ModifiableStructureInfo$StructureInfo$Builder", cap + "$ModifiableStructureInfo$StructureInfo$Builder");
        registerClass("net/neoforged/neoforge/common/world/StructureSettingsBuilder", cap + "$StructureSettingsBuilder");
        registerClass("net/neoforged/neoforge/common/world/StructureSettingsBuilder$StructureSpawnOverrideBuilder", cap + "$StructureSettingsBuilder$StructureSpawnOverrideBuilder");

        // Forge 1.20.1 specific package & class mappings
        String netHook = forgePkg + "LegacyNetworkAndHooksBridge";
        registerClass("net/minecraftforge/fml/DistExecutor", cap + "$DistExecutor");
        registerClass("net/minecraftforge/fml/DistExecutor$SafeRunnable", cap + "$DistExecutor$SafeRunnable");
        registerClass("net/minecraftforge/fml/DistExecutor$SafeSupplier", cap + "$DistExecutor$SafeSupplier");
        registerClass("net/minecraftforge/fml/DistExecutor$SafeCallable", cap + "$DistExecutor$SafeCallable");
        registerClass("net/minecraftforge/registries/IForgeRegistry", cap + "$IForgeRegistry");
        registerClass("net/minecraftforge/registries/ForgeRegistries", cap + "$ForgeRegistriesShim");
        registerClass("net/minecraftforge/registries/ForgeRegistries$Keys", cap + "$ForgeRegistriesShim$Keys");
        registerClass("net/minecraftforge/registries/tags/ITagManager", cap + "$ITagManager");
        registerClass("net/minecraftforge/registries/tags/ITag", cap + "$ITag");
        registerClass("net/minecraftforge/common/capabilities/Capability", cap + "$Capability");
        registerClass("net/minecraftforge/common/capabilities/CapabilityManager", cap + "$CapabilityManager");
        registerClass("net/minecraftforge/common/capabilities/CapabilityToken", cap + "$CapabilityToken");
        registerClass("net/minecraftforge/common/capabilities/ForgeCapabilities", cap + "$ForgeCapabilities");
        registerClass("net/minecraftforge/common/capabilities/ICapabilityProvider", cap + "$ICapabilityProvider");
        registerClass("net/minecraftforge/common/capabilities/ICapabilitySerializable", cap + "$ICapabilitySerializable");
        registerClass("net/minecraftforge/common/util/LogicalSidedProvider", cap + "$LogicalSidedProvider");
        registerClass("net/minecraftforge/fml/loading/FMLPaths", cap + "$FMLPaths");
        registerClass("net/minecraftforge/client/model/generators/ConfiguredModel", cap + "$ConfiguredModel");
        registerClass("net/neoforged/neoforge/client/model/generators/ConfiguredModel", cap + "$ConfiguredModel");
        registerClass("net/minecraftforge/common/util/LazyOptional", cap + "$LazyOptional");
        registerClass("net/minecraftforge/common/util/NonNullSupplier", cap + "$NonNullSupplier");
        registerClass("net/minecraftforge/common/util/NonNullConsumer", cap + "$NonNullConsumer");
        registerClass("net/minecraftforge/common/util/NonNullFunction", cap + "$NonNullFunction");
        registerClass("net/minecraftforge/common/util/NonNullPredicate", cap + "$NonNullPredicate");
        registerClass("net/minecraftforge/common/util/TriPredicate", cap + "$TriPredicate");
        registerClass("net/minecraftforge/common/util/INBTSerializable", cap + "$INBTSerializable");
        registerClass("net/minecraftforge/common/ForgeHooks", cap + "$CommonHooks");
        registerClass("net/minecraftforge/common/ForgeMod", cap + "$NeoForgeMod");
        registerClass("net/minecraftforge/common/ToolAction", cap + "$ItemAbility");
        registerClass("net/minecraftforge/common/ToolActions", cap + "$ItemAbilities");
        registerClass("net/minecraftforge/common/ForgeTier", cap + "$SimpleTier");
        registerClass("net/minecraftforge/common/ForgeSpawnEggItem", cap + "$DeferredSpawnEggItem");
        registerClass("net/minecraftforge/common/TierSortingRegistry", cap + "$TierSortingRegistry");
        registerClass("net/minecraftforge/common/IForgeShearable", cap + "$IForgeShearable");
        registerClass("net/minecraftforge/common/util/ITeleporter", cap + "$ITeleporter");
        registerClass("net/minecraftforge/common/brewing/BrewingRecipeRegistry", cap + "$BrewingRecipeRegistry");
        registerClass("net/minecraftforge/common/extensions/IForgeMenuType", cap + "$IMenuTypeExtensionHelper");
        registerClass("net/minecraftforge/common/world/BiomeModifier", cap + "$BiomeModifier");
        registerClass("net/minecraftforge/common/world/BiomeModifier$Phase", cap + "$BiomeModifier$Phase");
        registerClass("net/minecraftforge/common/world/ModifiableBiomeInfo", cap + "$ModifiableBiomeInfo");
        registerClass("net/minecraftforge/common/world/ModifiableBiomeInfo$BiomeInfo", cap + "$ModifiableBiomeInfo$BiomeInfo");
        registerClass("net/minecraftforge/common/world/ModifiableBiomeInfo$BiomeInfo$Builder", cap + "$ModifiableBiomeInfo$BiomeInfo$Builder");
        registerClass("net/minecraftforge/common/world/MobSpawnSettingsBuilder", cap + "$MobSpawnSettingsBuilder");
        registerClass("net/minecraftforge/common/world/BiomeGenerationSettingsBuilder", cap + "$BiomeGenerationSettingsBuilder");
        registerClass("net/minecraftforge/common/world/StructureModifier", cap + "$StructureModifier");
        registerClass("net/minecraftforge/common/world/StructureModifier$Phase", cap + "$StructureModifier$Phase");
        registerClass("net/minecraftforge/common/world/ModifiableStructureInfo$StructureInfo$Builder", cap + "$ModifiableStructureInfo$StructureInfo$Builder");
        registerClass("net/minecraftforge/common/world/StructureSettingsBuilder", cap + "$StructureSettingsBuilder");
        registerClass("net/minecraftforge/common/world/StructureSettingsBuilder$StructureSpawnOverrideBuilder", cap + "$StructureSettingsBuilder$StructureSpawnOverrideBuilder");
        registerClass("net/minecraftforge/common/world/ForgeBiomeModifiers$AddSpawnsBiomeModifier", cap + "$BiomeModifiers$AddSpawnsBiomeModifier");
        registerClass("net/minecraftforge/common/data/ForgeAdvancementProvider", cap + "$AdvancementProvider");
        registerClass("net/minecraftforge/common/data/ForgeAdvancementProvider$AdvancementGenerator", cap + "$AdvancementProvider$AdvancementGenerator");
        registerClass("net/minecraftforge/common/data/LanguageProvider", cap + "$LanguageProvider");
        registerClass("net/minecraftforge/items/ItemHandlerHelper", cap + "$ItemHandlerHelper");
        registerClass("net/minecraftforge/items/ItemStackHandler", cap + "$ItemStackHandler");
        registerClass("net/minecraftforge/items/SlotItemHandler", cap + "$SlotItemHandler");
        registerClass("net/minecraftforge/items/wrapper/SidedInvWrapper", cap + "$SidedInvWrapper");
        registerClass("net/minecraftforge/items/wrapper/CombinedInvWrapper", cap + "$CombinedInvWrapper");
        registerClass("net/minecraftforge/items/wrapper/EmptyHandler", cap + "$EmptyHandler");
        registerClass("net/minecraftforge/fluids/FluidUtil", cap + "$FluidUtil");
        registerClass("net/minecraftforge/fluids/capability/IFluidHandler", cap + "$IFluidHandler");
        registerClass("net/minecraftforge/fluids/capability/IFluidHandler$FluidAction", cap + "$IFluidHandler$FluidAction");
        registerClass("net/minecraftforge/fluids/capability/IFluidHandlerItem", cap + "$IFluidHandlerItem");
        registerClass("net/minecraftforge/fluids/capability/templates/FluidTank", cap + "$FluidTank");
        registerClass("net/minecraftforge/fluids/capability/wrappers/FluidBucketWrapper", cap + "$FluidBucketWrapper");
        registerClass("net/minecraftforge/energy/IEnergyStorage", cap + "$IEnergyStorage");
        registerClass("net/minecraftforge/energy/EnergyStorage", cap + "$EnergyStorage");
        registerClass("net/minecraftforge/entity/IEntityAdditionalSpawnData", cap + "$IEntityWithComplexSpawn");
        registerClass("net/minecraftforge/network/NetworkRegistry", netHook + "$NetworkRegistry");
        registerClass("net/minecraftforge/network/NetworkRegistry$ChannelBuilder", netHook + "$NetworkRegistry$ChannelBuilder");
        registerClass("net/minecraftforge/network/simple/SimpleChannel", netHook + "$SimpleChannel");
        registerClass("net/minecraftforge/network/simple/IndexedMessageCodec", netHook + "$IndexedMessageCodec");
        registerClass("net/minecraftforge/network/simple/IndexedMessageCodec$MessageHandler", netHook + "$IndexedMessageCodecMessageHandler");
        registerClass("net/minecraftforge/network/NetworkEvent", netHook + "$NetworkEvent");
        registerClass("net/minecraftforge/network/NetworkEvent$Context", netHook + "$NetworkEvent$Context");
        registerClass("net/minecraftforge/network/NetworkDirection", netHook + "$NetworkDirection");
        registerClass("net/minecraftforge/network/NetworkHooks", netHook + "$NetworkHooks");
        registerClass("net/minecraftforge/network/PlayMessages", netHook + "$PlayMessages");
        registerClass("net/minecraftforge/network/PlayMessages$SpawnEntity", netHook + "$PlayMessages$SpawnEntity");
        registerClass("net/minecraftforge/network/PacketDistributor", netHook + "$PacketDistributor");
        registerClass("net/minecraftforge/network/PacketDistributor$PacketTarget", netHook + "$PacketTarget");
        registerClass("net/minecraftforge/client/model/generators/CustomLoaderBuilder", cap + "$CustomLoaderBuilder");
        registerClass("net/minecraftforge/client/model/generators/loaders/ItemLayerModelBuilder", cap + "$ItemLayerModelBuilder");
        registerClass("net/minecraftforge/client/model/generators/MultiPartBlockStateBuilder$PartBuilder$ConditionGroup", cap + "$PartialBlockstate");
        registerClass("net/neoforged/fml/ModLoader", cap + "$ModLoader");
        registerClass("net/neoforged/fml/javafmlmod/FMLModContainer", cap + "$FMLModContainer");
        registerClass("net/neoforged/fml/loading/FMLPaths", cap + "$FMLPaths");
        registerClass("net/neoforged/fml/jarcontents/JarContents", cap + "$JarContents");
        registerClass("net/neoforged/neoforgespi/language/ModFileScanData", cap + "$ModFileScanData");
        registerClass("net/neoforged/neoforgespi/language/ModFileScanData$AnnotationData", cap + "$ModFileScanData$AnnotationData");
        registerClass("net/neoforged/fml/LogicalSide", cap + "$LogicalSide");
        registerClass("net/neoforged/fml/util/thread/EffectiveSide", cap + "$EffectiveSide");
        registerClass("net/neoforged/fml/util/ObfuscationReflectionHelper", cap + "$ObfuscationReflectionHelper");
        registerClass("net/neoforged/fml/common/asm/enumextension/IExtensibleEnum", cap + "$IExtensibleEnum");
        registerClass("net/neoforged/fml/common/asm/enumextension/EnumProxy", cap + "$EnumProxy");
        registerClass("net/neoforged/fml/javafmlmod/AutomaticEventSubscriber", cap + "$AutomaticEventSubscriber");
        registerClass("net/neoforged/fml/InterModComms", cap + "$InterModComms");
        registerClass("net/neoforged/fml/InterModComms$IMCMessage", cap + "$InterModComms$IMCMessage");
        registerClass("net/neoforged/fml/ModLoadingException", cap + "$ModLoadingException");
        registerClass("net/neoforged/fml/loading/LoadingModList", cap + "$LoadingModList");
        registerClass("net/neoforged/fml/loading/moddiscovery/ModFileInfo", cap + "$ModFileInfo");
        registerClass("net/neoforged/fml/loading/moddiscovery/ModInfo", cap + "$ModInfo");
        registerClass("net/neoforged/neoforgespi/language/IModFileInfo", cap + "$IModFileInfo");
        registerClass("net/neoforged/neoforgespi/language/IModInfo", cap + "$IModInfo");
        registerClass("net/neoforged/neoforgespi/locating/IModFile", cap + "$IModFile");

        String cliGui = forgePkg + "LegacyClientExtensionsAndGuiBridge";
        String[][] cliGuiMappings = {
                {"gui/IConfigScreenFactory", "IConfigScreenFactory"},
                {"gui/ConfigurationScreen", "ConfigurationScreen"},
                {"gui/ConfigurationScreen$TranslationChecker", "ConfigurationScreen$TranslationChecker"},
                {"gui/ConfigurationScreen$ConfigurationSectionScreen", "ConfigurationScreen$ConfigurationSectionScreen"},
                {"gui/ConfigurationScreen$ConfigurationSectionScreen$Context", "ConfigurationScreen$ConfigurationSectionScreen$Context"},
                {"gui/ConfigurationScreen$ConfigurationSectionScreen$Element", "ConfigurationScreen$ConfigurationSectionScreen$Element"},
                {"gui/ConfigurationScreen$ConfigurationSectionScreen$Filter", "ConfigurationScreen$ConfigurationSectionScreen$Filter"},
                {"gui/widget/ExtendedButton", "ExtendedButton"},
                {"extensions/common/IClientItemExtensions", "IClientItemExtensions"},
                {"extensions/common/IClientBlockExtensions", "IClientBlockExtensions"},
                {"extensions/common/IClientFluidTypeExtensions", "IClientFluidTypeExtensions"},
                {"extensions/common/IClientMobEffectExtensions", "IClientMobEffectExtensions"},
                {"IArmPoseTransformer", "IArmPoseTransformer"},
                {"IItemDecorator", "IItemDecorator"},
                {"gui/GuiLayer", "GuiLayer"},
                {"gui/VanillaGuiLayers", "VanillaGuiLayers"},
                {"settings/IKeyConflictContext", "IKeyConflictContext"},
                {"settings/KeyConflictContext", "KeyConflictContext"},
                {"settings/KeyModifier", "KeyModifier"},
                {"ClientHooks", "ClientHooks"},
                {"ChunkRenderTypeSet", "ChunkRenderTypeSet"},
                {"model/data/ModelData", "ModelData"},
                {"model/data/ModelData$Builder", "ModelData$Builder"},
                {"fluid/FluidTintSource", "FluidTintSource"},
                {"model/DelegateBlockStateModel", "DelegateBlockStateModel"},
                {"model/DynamicBlockStateModel", "DynamicBlockStateModel"},
                {"model/ComposedModelState", "ComposedModelState"},
                {"model/ExtraFaceData", "ExtraFaceData"},
                {"model/block/CustomUnbakedBlockStateModel", "CustomUnbakedBlockStateModel"},
                {"model/standalone/SimpleUnbakedStandaloneModel", "SimpleUnbakedStandaloneModel"},
                {"model/standalone/StandaloneModelKey", "StandaloneModelKey"},
                {"model/standalone/UnbakedStandaloneModel", "UnbakedStandaloneModel"},
                {"CustomBlockOutlineRenderer", "CustomBlockOutlineRenderer"},
                {"CustomWeatherEffectRenderer", "CustomWeatherEffectRenderer"},
                {"CustomSkyboxRenderer", "CustomSkyboxRenderer"},
                {"CustomEnvironmentEffectsRendererManager", "CustomEnvironmentEffectsRendererManager"},
                {"gui/map/IMapDecorationRenderer", "IMapDecorationRenderer"},
                {"renderstate/MapDecorationRenderStateModifier", "MapDecorationRenderStateModifier"}
        };
        for (String[] pair : cliGuiMappings) {
            registerClass("net/neoforged/neoforge/client/" + pair[0], cliGui + "$" + pair[1]);
            registerClass("net/minecraftforge/client/" + pair[0], cliGui + "$" + pair[1]);
        }
        registerClass("net/neoforged/neoforge/client/model/data/ModelDataManager", cliGui + "$ModelDataManager");
        registerClass("net/minecraftforge/client/model/data/ModelDataManager", cliGui + "$ModelDataManager");
        registerClass("net/minecraftforge/client/ForgeHooksClient", cliGui + "$ClientHooks");
        registerClass("net/minecraftforge/client/gui/widget/ForgeSlider", cliGui + "$ForgeSlider");
        registerClass("net/minecraftforge/client/model/BakedModelWrapper", cliGui + "$BakedModelWrapper");
        registerClass("net/minecraftforge/client/gui/overlay/NamedGuiOverlay", cliGui + "$NamedGuiOverlay");
        registerClass("net/minecraftforge/client/gui/overlay/VanillaGuiOverlay", cliGui + "$VanillaGuiOverlay");
        registerClass("net/neoforged/neoforge/entity/IEntityWithComplexSpawn", cap + "$IEntityWithComplexSpawn");
        registerClass("net/minecraftforge/fml/LogicalSide", cap + "$LogicalSide");
        registerClass("net/minecraftforge/fml/util/thread/EffectiveSide", cap + "$EffectiveSide");
        registerClass("net/minecraftforge/fml/ModLoadingException", cap + "$ModLoadingException");
        registerClass("net/minecraftforge/forgespi/locating/IModFile", cap + "$IModFile");
        registerClass("net/minecraftforge/forgespi/language/IModFileInfo", cap + "$IModFileInfo");
        registerClass("net/minecraftforge/forgespi/language/IModInfo", cap + "$IModInfo");
    }

    private void registerExternalLibraryBridges() {
        String extCls = "io/github/mcbridge/shim/external/LegacyExternalLibsBridge";
        registerClass("tamaized/beanification/BeanContext", extCls + "$BeanContext");
        registerClass("tamaized/beanification/Component", extCls + "$Component");
        registerClass("tamaized/beanification/Configurable", extCls + "$Configurable");
        registerClass("tamaized/beanification/Autowired", extCls + "$Autowired");
        registerClass("tamaized/beanification/PostConstruct", extCls + "$PostConstruct");
        registerClass("org/apache/maven/artifact/versioning/ArtifactVersion", extCls + "$ArtifactVersion");
        registerClass("org/apache/maven/artifact/versioning/DefaultArtifactVersion", extCls + "$DefaultArtifactVersion");
        registerClass("com/electronwill/nightconfig/core/UnmodifiableConfig", extCls + "$UnmodifiableConfig");
        registerClass("com/electronwill/nightconfig/core/UnmodifiableConfig$Entry", extCls + "$UnmodifiableConfig$Entry");
        registerClass("org/codehaus/plexus/util/StringUtils", extCls + "$StringUtils");
    }

    private void registerWerewolvesVampirismBridges() {
        String vb = "io/github/mcbridge/shim/vampirism/LegacyVampirismBridge";
        String[][] mappings = {
                {"de/teamlapen/lib/HelperLib", "HelperLib"},
                {"de/teamlapen/lib/HelperRegistry", "HelperRegistry"},
                {"de/teamlapen/lib/lib/blockentity/InventoryBlockEntity", "InventoryBlockEntity"},
                {"de/teamlapen/lib/lib/client/gui/ProgressBar", "ProgressBar"},
                {"de/teamlapen/lib/lib/client/gui/components/HoverList", "HoverList"},
                {"de/teamlapen/lib/lib/client/gui/components/HoverList$Builder", "HoverList$Builder"},
                {"de/teamlapen/lib/lib/data/BaseItemModelGenerator", "BaseItemModelGenerator"},
                {"de/teamlapen/lib/lib/inventory/InventoryContainerMenu", "InventoryContainerMenu"},
                {"de/teamlapen/lib/lib/inventory/InventoryContainerMenu$SelectorInfo", "InventoryContainerMenu$SelectorInfo"},
                {"de/teamlapen/lib/lib/inventory/InventoryHelper", "InventoryHelper"},
                {"de/teamlapen/lib/lib/storage/ISyncableSaveData", "ISyncableSaveData"},
                {"de/teamlapen/lib/lib/util/BasicCommand", "BasicCommand"},
                {"de/teamlapen/lib/lib/util/IInitListener", "IInitListener"},
                {"de/teamlapen/lib/lib/util/IInitListener$Step", "IInitListener$Step"},
                {"de/teamlapen/lib/lib/util/ModDisplayItemGenerator", "ModDisplayItemGenerator"},
                {"de/teamlapen/lib/lib/util/MultilineTooltip", "MultilineTooltip"},
                {"de/teamlapen/lib/lib/util/UtilLib", "UtilLib"},
                {"de/teamlapen/lib/util/OptifineHandler", "OptifineHandler"},
                {"de/teamlapen/vampirism/advancements/critereon/FactionCriterionTrigger", "FactionCriterionTrigger"},
                {"de/teamlapen/vampirism/advancements/critereon/FactionCriterionTrigger$TriggerInstance", "FactionCriterionTrigger$TriggerInstance"},
                {"de/teamlapen/vampirism/advancements/critereon/FactionSubPredicate", "FactionSubPredicate"},
                {"de/teamlapen/vampirism/advancements/critereon/PlayerFactionSubPredicate", "PlayerFactionSubPredicate"},
                {"de/teamlapen/vampirism/api/VampirismAPI", "VampirismAPI"},
                {"de/teamlapen/vampirism/api/entity/CaptureEntityEntry", "CaptureEntityEntry"},
                {"de/teamlapen/vampirism/api/entity/EntityClassType", "EntityClassType"},
                {"de/teamlapen/vampirism/api/entity/IEntityLeader", "IEntityLeader"},
                {"de/teamlapen/vampirism/api/entity/IExtendedCreatureVampirism", "IExtendedCreatureVampirism"},
                {"de/teamlapen/vampirism/api/entity/IFactionMob", "IFactionMob"},
                {"de/teamlapen/vampirism/api/entity/IVillageCaptureEntity", "IVillageCaptureEntity"},
                {"de/teamlapen/vampirism/api/entity/actions/DefaultEntityAction", "DefaultEntityAction"},
                {"de/teamlapen/vampirism/api/entity/actions/EntityActionTier", "EntityActionTier"},
                {"de/teamlapen/vampirism/api/entity/effect/EffectInstanceWithSource", "EffectInstanceWithSource"},
                {"de/teamlapen/vampirism/api/entity/factions/IFaction", "IFaction"},
                {"de/teamlapen/vampirism/api/entity/factions/IFactionEntity", "IFactionEntity"},
                {"de/teamlapen/vampirism/api/entity/factions/IFactionPlayerHandler", "IFactionPlayerHandler"},
                {"de/teamlapen/vampirism/api/entity/factions/IFactionRegistry", "IFactionRegistry"},
                {"de/teamlapen/vampirism/api/entity/factions/IFactionVillage", "IFactionVillage"},
                {"de/teamlapen/vampirism/api/entity/factions/IFactionVillageBuilder", "IFactionVillageBuilder"},
                {"de/teamlapen/vampirism/api/entity/factions/ILordPlayerBuilder", "ILordPlayerBuilder"},
                {"de/teamlapen/vampirism/api/entity/factions/IMinionBuilder", "IMinionBuilder"},
                {"de/teamlapen/vampirism/api/entity/factions/IMinionBuilder$IMinionCommandBuilder", "IMinionBuilder$IMinionCommandBuilder"},
                {"de/teamlapen/vampirism/api/entity/factions/IPlayableFaction", "IPlayableFaction"},
                {"de/teamlapen/vampirism/api/entity/factions/IPlayableFaction$TitleGender", "IPlayableFaction$TitleGender"},
                {"de/teamlapen/vampirism/api/entity/factions/IPlayableFactionBuilder", "IPlayableFactionBuilder"},
                {"de/teamlapen/vampirism/api/entity/minion/IMinionTask", "IMinionTask"},
                {"de/teamlapen/vampirism/api/entity/player/IFactionPlayer", "IFactionPlayer"},
                {"de/teamlapen/vampirism/api/entity/player/actions/DefaultAction", "DefaultAction"},
                {"de/teamlapen/vampirism/api/entity/player/actions/IAction", "IAction"},
                {"de/teamlapen/vampirism/api/entity/player/actions/IAction$ActivationContext", "IAction$ActivationContext"},
                {"de/teamlapen/vampirism/api/entity/player/actions/IAction$PERM", "IAction$PERM"},
                {"de/teamlapen/vampirism/api/entity/player/actions/IActionHandler", "IActionHandler"},
                {"de/teamlapen/vampirism/api/entity/player/actions/ILastingAction", "ILastingAction"},
                {"de/teamlapen/vampirism/api/entity/player/refinement/IRefinement", "IRefinement"},
                {"de/teamlapen/vampirism/api/entity/player/refinement/IRefinementSet", "IRefinementSet"},
                {"de/teamlapen/vampirism/api/entity/player/refinement/IRefinementSet$Rarity", "IRefinementSet$Rarity"},
                {"de/teamlapen/vampirism/api/entity/player/skills/ISkill", "ISkill"},
                {"de/teamlapen/vampirism/api/entity/player/skills/ISkillHandler", "ISkillHandler"},
                {"de/teamlapen/vampirism/api/entity/player/task/Task", "Task"},
                {"de/teamlapen/vampirism/api/entity/player/task/TaskReward", "TaskReward"},
                {"de/teamlapen/vampirism/api/entity/player/task/TaskUnlocker", "TaskUnlocker"},
                {"de/teamlapen/vampirism/api/entity/player/vampire/IDrinkBloodContext", "IDrinkBloodContext"},
                {"de/teamlapen/vampirism/api/entity/vampire/IVampire", "IVampire"},
                {"de/teamlapen/vampirism/api/event/VampirismVillageEvent", "VampirismVillageEvent"},
                {"de/teamlapen/vampirism/api/event/VampirismVillageEvent$MakeAggressive", "VampirismVillageEvent$MakeAggressive"},
                {"de/teamlapen/vampirism/api/event/VampirismVillageEvent$SpawnNewVillager", "VampirismVillageEvent$SpawnNewVillager"},
                {"de/teamlapen/vampirism/api/event/VampirismVillageEvent$VillagerCaptureFinish", "VampirismVillageEvent$VillagerCaptureFinish"},
                {"de/teamlapen/vampirism/api/event/VampirismVillageEvent$VillagerCaptureFinish$Post", "VampirismVillageEvent$VillagerCaptureFinish$Post"},
                {"de/teamlapen/vampirism/api/event/VampirismVillageEvent$VillagerCaptureFinish$Pre", "VampirismVillageEvent$VillagerCaptureFinish$Pre"},
                {"de/teamlapen/vampirism/api/items/IFactionExclusiveItem", "IFactionExclusiveItem"},
                {"de/teamlapen/vampirism/api/items/IItemWithTier", "IItemWithTier"},
                {"de/teamlapen/vampirism/api/items/IItemWithTier$TIER", "IItemWithTier$TIER"},
                {"de/teamlapen/vampirism/api/items/IRefinementItem", "IRefinementItem"},
                {"de/teamlapen/vampirism/api/items/IRefinementItem$AccessorySlotType", "IRefinementItem$AccessorySlotType"},
                {"de/teamlapen/vampirism/api/items/IVampirismCrossbowArrow", "IVampirismCrossbowArrow"},
                {"de/teamlapen/vampirism/api/world/ICaptureAttributes", "ICaptureAttributes"},
                {"de/teamlapen/vampirism/api/world/ITotem", "ITotem"},
                {"de/teamlapen/vampirism/blockentity/TotemBlockEntity", "TotemBlockEntity"},
                {"de/teamlapen/vampirism/blocks/TotemTopBlock", "TotemTopBlock"},
                {"de/teamlapen/vampirism/client/gui/screens/AppearanceScreen", "AppearanceScreen"},
                {"de/teamlapen/vampirism/client/gui/screens/MinionStatsScreen", "MinionStatsScreen"},
                {"de/teamlapen/vampirism/client/gui/screens/VampirismContainerScreen", "VampirismContainerScreen"},
                {"de/teamlapen/vampirism/client/model/armor/VampirismArmorModel", "VampirismArmorModel"},
                {"de/teamlapen/vampirism/client/renderer/entity/DualBipedRenderer", "DualBipedRenderer"},
                {"de/teamlapen/vampirism/client/renderer/entity/layers/TaskMasterTypeLayer", "TaskMasterTypeLayer"},
                {"de/teamlapen/vampirism/config/BalanceConfig", "BalanceConfig"},
                {"de/teamlapen/vampirism/config/BalanceMobProps", "BalanceMobProps"},
                {"de/teamlapen/vampirism/config/ClientConfig", "ClientConfig"},
                {"de/teamlapen/vampirism/config/CommonConfig", "CommonConfig"},
                {"de/teamlapen/vampirism/config/ServerConfig", "ServerConfig"},
                {"de/teamlapen/vampirism/config/VampirismConfig", "VampirismConfig"},
                {"de/teamlapen/vampirism/core/ModAdvancements", "ModAdvancements"},
                {"de/teamlapen/vampirism/core/ModBlocks", "ModBlocks"},
                {"de/teamlapen/vampirism/core/ModItems", "ModItems"},
                {"de/teamlapen/vampirism/core/ModParticles", "ModParticles"},
                {"de/teamlapen/vampirism/core/ModRegistries", "ModRegistries"},
                {"de/teamlapen/vampirism/core/ModStats", "ModStats"},
                {"de/teamlapen/vampirism/core/ModTags", "ModTags"},
                {"de/teamlapen/vampirism/core/ModTags$Biomes", "ModTags$Biomes"},
                {"de/teamlapen/vampirism/core/ModTags$Blocks", "ModTags$Blocks"},
                {"de/teamlapen/vampirism/core/ModTags$Entities", "ModTags$Entities"},
                {"de/teamlapen/vampirism/core/ModTags$Items", "ModTags$Items"},
                {"de/teamlapen/vampirism/core/ModTags$Professions", "ModTags$Professions"},
                {"de/teamlapen/vampirism/data/provider/parent/SkillTreeProvider", "SkillTreeProvider"},
                {"de/teamlapen/vampirism/data/provider/parent/SkillTreeProvider$SkillTreeOutput", "SkillTreeProvider$SkillTreeOutput"},
                {"de/teamlapen/vampirism/data/recipebuilder/AlchemicalCauldronRecipeBuilder", "AlchemicalCauldronRecipeBuilder"},
                {"de/teamlapen/vampirism/data/recipebuilder/AlchemyTableRecipeBuilder", "AlchemyTableRecipeBuilder"},
                {"de/teamlapen/vampirism/data/recipebuilder/ShapedWeaponTableRecipeBuilder", "ShapedWeaponTableRecipeBuilder"},
                {"de/teamlapen/vampirism/effects/BadOmenEffect", "BadOmenEffect"},
                {"de/teamlapen/vampirism/entity/CrossbowArrowEntity", "CrossbowArrowEntity"},
                {"de/teamlapen/vampirism/entity/ExtendedCreature", "ExtendedCreature"},
                {"de/teamlapen/vampirism/entity/IDefaultTaskMasterEntity", "IDefaultTaskMasterEntity"},
                {"de/teamlapen/vampirism/entity/VampirismEntity", "VampirismEntity"},
                {"de/teamlapen/vampirism/entity/ai/goals/AttackVillageGoal", "AttackVillageGoal"},
                {"de/teamlapen/vampirism/entity/ai/goals/DefendVillageGoal", "DefendVillageGoal"},
                {"de/teamlapen/vampirism/entity/ai/goals/ForceLookEntityGoal", "ForceLookEntityGoal"},
                {"de/teamlapen/vampirism/entity/ai/goals/LookAtClosestVisibleGoal", "LookAtClosestVisibleGoal"},
                {"de/teamlapen/vampirism/entity/factions/FactionPlayerHandler", "FactionPlayerHandler"},
                {"de/teamlapen/vampirism/entity/hunter/BasicHunterEntity", "BasicHunterEntity"},
                {"de/teamlapen/vampirism/entity/hunter/BasicHunterEntity$IMob", "BasicHunterEntity$IMob"},
                {"de/teamlapen/vampirism/entity/hunter/HunterBaseEntity", "HunterBaseEntity"},
                {"de/teamlapen/vampirism/entity/minion/MinionEntity", "MinionEntity"},
                {"de/teamlapen/vampirism/entity/minion/management/CollectResourcesTask", "CollectResourcesTask"},
                {"de/teamlapen/vampirism/entity/minion/management/MinionData", "MinionData"},
                {"de/teamlapen/vampirism/entity/minion/management/MinionInventory", "MinionInventory"},
                {"de/teamlapen/vampirism/entity/minion/management/MinionTasks", "MinionTasks"},
                {"de/teamlapen/vampirism/entity/minion/management/PlayerMinionController", "PlayerMinionController"},
                {"de/teamlapen/vampirism/entity/player/FactionBasePlayer", "FactionBasePlayer"},
                {"de/teamlapen/vampirism/entity/player/LevelAttributeModifier", "LevelAttributeModifier"},
                {"de/teamlapen/vampirism/entity/player/actions/ActionHandler", "ActionHandler"},
                {"de/teamlapen/vampirism/entity/player/actions/ActionHandler$ActivationContext", "ActionHandler$ActivationContext"},
                {"de/teamlapen/vampirism/entity/player/hunter/skills/HunterSkills", "HunterSkills"},
                {"de/teamlapen/vampirism/entity/player/lord/skills/LordSkills", "LordSkills"},
                {"de/teamlapen/vampirism/entity/player/refinements/Refinement", "Refinement"},
                {"de/teamlapen/vampirism/entity/player/refinements/RefinementSet", "RefinementSet"},
                {"de/teamlapen/vampirism/entity/player/skills/ActionSkill", "ActionSkill"},
                {"de/teamlapen/vampirism/entity/player/skills/SkillHandler", "SkillHandler"},
                {"de/teamlapen/vampirism/entity/player/skills/SkillNode", "SkillNode"},
                {"de/teamlapen/vampirism/entity/player/skills/SkillTree", "SkillTree"},
                {"de/teamlapen/vampirism/entity/player/skills/SkillTreeConfiguration", "SkillTreeConfiguration"},
                {"de/teamlapen/vampirism/entity/player/skills/SkillTreeConfiguration$SkillTreeNodeConfiguration", "SkillTreeConfiguration$SkillTreeNodeConfiguration"},
                {"de/teamlapen/vampirism/entity/player/skills/VampirismSkill", "VampirismSkill"},
                {"de/teamlapen/vampirism/entity/player/tasks/TaskBuilder", "TaskBuilder"},
                {"de/teamlapen/vampirism/entity/player/tasks/reward/LordLevelReward", "LordLevelReward"},
                {"de/teamlapen/vampirism/entity/player/tasks/reward/RefinementItemReward", "RefinementItemReward"},
                {"de/teamlapen/vampirism/entity/player/tasks/unlock/LordLvlUnlocker", "LordLvlUnlocker"},
                {"de/teamlapen/vampirism/entity/player/tasks/unlock/LvlUnlocker", "LvlUnlocker"},
                {"de/teamlapen/vampirism/entity/player/vampire/VampirePlayer", "VampirePlayer"},
                {"de/teamlapen/vampirism/entity/vampire/DrinkBloodContext", "DrinkBloodContext"},
                {"de/teamlapen/vampirism/entity/vampire/VampireBaseEntity", "VampireBaseEntity"},
                {"de/teamlapen/vampirism/inventory/TaskBoardMenu", "TaskBoardMenu"},
                {"de/teamlapen/vampirism/items/VampireRefinementItem", "VampireRefinementItem"},
                {"de/teamlapen/vampirism/items/VampirismItemBloodFoodItem", "VampirismItemBloodFoodItem"},
                {"de/teamlapen/vampirism/items/oil/WeaponOil", "WeaponOil"},
                {"de/teamlapen/vampirism/mixin/accessor/MultiNoiseBiomeSourceParameterListPresetAccessor", "MultiNoiseBiomeSourceParameterListPresetAccessor"},
                {"de/teamlapen/vampirism/mixin/accessor/TileEntityTypeAccessor", "TileEntityTypeAccessor"},
                {"de/teamlapen/vampirism/modcompat/guide/EntryText", "EntryText"},
                {"de/teamlapen/vampirism/modcompat/guide/GuideBook", "GuideBook"},
                {"de/teamlapen/vampirism/modcompat/guide/VampirismGuideBookCategoriesEvent", "VampirismGuideBookCategoriesEvent"},
                {"de/teamlapen/vampirism/modcompat/guide/pages/PageTable", "PageTable"},
                {"de/teamlapen/vampirism/modcompat/guide/pages/PageTable$Builder", "PageTable$Builder"},
                {"de/teamlapen/vampirism/network/ServerboundAppearancePacket", "ServerboundAppearancePacket"},
                {"de/teamlapen/vampirism/util/DamageHandler", "DamageHandler"},
                {"de/teamlapen/vampirism/util/Helper", "Helper"},
                {"de/teamlapen/vampirism/util/LordTitles", "LordTitles"},
                {"de/teamlapen/vampirism/util/RegUtil", "RegUtil"},
                {"de/teamlapen/vampirism/util/ScoreboardUtil", "ScoreboardUtil"},
                {"de/teamlapen/vampirism/util/TotemHelper", "TotemHelper"},
                {"de/teamlapen/vampirism/world/MinionWorldData", "MinionWorldData"},
                {"de/teamlapen/vampirism/world/gen/modifier/ExtendedAddSpawnsBiomeModifier", "ExtendedAddSpawnsBiomeModifier"},
                {"de/teamlapen/vampirism/world/gen/modifier/ExtendedAddSpawnsBiomeModifier$ExtendedSpawnData", "ExtendedAddSpawnsBiomeModifier$ExtendedSpawnData"},
                {"de/teamlapen/vampirism/world/loot/functions/AddBookNbtFunction", "AddBookNbtFunction"},
                {"de/teamlapen/vampirism/world/loot/functions/RefinementSetFunction", "RefinementSetFunction"}
        };
        for (String[] pair : mappings) {
            registerClass(pair[0], vb + "$" + pair[1]);
        }

        // Redirects on the shared TeamLapen classes
        String vKeys = "de/teamlapen/vampirism/api/VampirismRegistries$Keys";
        String fKeys = "de/teamlapen/faction/api/FactionRegistries$Keys";
        String rkDesc = "Lnet/minecraft/resources/ResourceKey;";
        for (String movedKey : new String[]{"ACTION", "MINION_TASK", "REFINEMENT", "REFINEMENT_SET", "SKILL", "SKILL_TREE", "TASK"}) {
            registerField(vKeys, movedKey, rkDesc, fKeys, movedKey, rkDesc);
        }
        registerField(vKeys, "ENTITY_ACTION", rkDesc, vb + "$Keys", "ENTITY_ACTION", rkDesc);
        registerField(vKeys, "SKILL_NODE", rkDesc, vb + "$Keys", "SKILL_NODE", rkDesc);
        registerField(
                "de/teamlapen/vampirism/api/VReference", "PERMANENT_INVISIBLE_MOB_EFFECT",
                "Lnet/minecraft/resources/Identifier;",
                vb, "PERMANENT_INVISIBLE_MOB_EFFECT", "Lnet/minecraft/resources/Identifier;"
        );
        registerField(
                "de/teamlapen/vampirism/client/core/ModKeys", "SUCK",
                "Lnet/minecraft/client/KeyMapping;",
                "de/teamlapen/vampirism/client/core/ModKeys", "SUCK_BLOOD",
                "Lnet/minecraft/client/KeyMapping;"
        );
        registerField(
                "de/teamlapen/vampirism/client/core/ModKeys", "MINION",
                "Lnet/minecraft/client/KeyMapping;",
                vb, "MINION_KEY_STUB",
                "Lnet/minecraft/client/KeyMapping;"
        );

        // Mixin accessor calls rewritten directly to static helpers (paired with CHECKCAST removal)
        String betAccOld = "de/teamlapen/vampirism/mixin/accessor/TileEntityTypeAccessor";
        String betAccNew = vb + "$TileEntityTypeAccessor";
        for (String owner : new String[]{betAccOld, betAccNew}) {
            registerMethod(owner, "getValidBlocks", "()Ljava/util/Set;", Opcodes.INVOKESTATIC, vb, "getTileEntityValidBlocks", "(Ljava/lang/Object;)Ljava/util/Set;", false);
            registerMethod(owner, "setValidBlocks", "(Ljava/util/Set;)V", Opcodes.INVOKESTATIC, vb, "setTileEntityValidBlocks", "(Ljava/lang/Object;Ljava/util/Set;)V", false);
        }
        String presetAccOld = "de/teamlapen/vampirism/mixin/accessor/MultiNoiseBiomeSourceParameterListPresetAccessor";
        String presetAccNew = vb + "$MultiNoiseBiomeSourceParameterListPresetAccessor";
        String spDesc = "Lnet/minecraft/world/level/biome/MultiNoiseBiomeSourceParameterList$Preset$SourceProvider;";
        for (String owner : new String[]{presetAccOld, presetAccNew}) {
            registerMethod(owner, "getProvider", "()" + spDesc, Opcodes.INVOKESTATIC, vb, "getBiomePresetProvider", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
            registerMethod(owner, "setProvider", "(" + spDesc + ")V", Opcodes.INVOKESTATIC, vb, "setBiomePresetProvider", "(Ljava/lang/Object;Ljava/lang/Object;)V", false);
        }

        // Werewolves compatibility bridges & Mixin static @Invoker/@Accessor redirects
        registerClass("de/teamlapen/vampirism/api/items/IEntityCrossbowArrow", vb + "$IEntityCrossbowArrow");
        registerMethod(
                "de/teamlapen/werewolves/mixin/ObjectiveCriteriaAccessor", "registerCustom",
                "(Ljava/lang/String;)Lnet/minecraft/world/scores/criteria/ObjectiveCriteria;",
                Opcodes.INVOKESTATIC,
                "net/minecraft/world/scores/criteria/ObjectiveCriteria", "registerCustom",
                "(Ljava/lang/String;)Lnet/minecraft/world/scores/criteria/ObjectiveCriteria;",
                false
        );
        registerMethod(
                "de/teamlapen/werewolves/mixin/BlockFamiliesAccessor", "familyBuilder",
                "(Lnet/minecraft/world/level/block/Block;)Lnet/minecraft/data/BlockFamily$Builder;",
                Opcodes.INVOKESTATIC,
                vb, "werewolvesFamilyBuilder",
                "(Lnet/minecraft/world/level/block/Block;)Lnet/minecraft/data/BlockFamily$Builder;",
                false
        );
        registerMethod(
                "de/teamlapen/werewolves/mixin/SmithingTemplateItemAccessor", "getDescriptionFormat",
                "()Lnet/minecraft/ChatFormatting;",
                Opcodes.INVOKESTATIC,
                vb, "smithingDescriptionFormat", "()Lnet/minecraft/ChatFormatting;", false
        );
        registerMethod(
                "de/teamlapen/werewolves/mixin/SmithingTemplateItemAccessor", "getTitleFormat",
                "()Lnet/minecraft/ChatFormatting;",
                Opcodes.INVOKESTATIC,
                vb, "smithingTitleFormat", "()Lnet/minecraft/ChatFormatting;", false
        );
        registerMethod(
                "de/teamlapen/werewolves/mixin/SmithingTemplateItemAccessor", "getEmptySlotHelmet",
                "()Lnet/minecraft/resources/Identifier;",
                Opcodes.INVOKESTATIC,
                vb, "smithingEmptySlotHelmet", "()Lnet/minecraft/resources/Identifier;", false
        );
        registerMethod(
                "de/teamlapen/werewolves/mixin/SmithingTemplateItemAccessor", "getEmptySlotChestplate",
                "()Lnet/minecraft/resources/Identifier;",
                Opcodes.INVOKESTATIC,
                vb, "smithingEmptySlotChestplate", "()Lnet/minecraft/resources/Identifier;", false
        );
        registerMethod(
                "de/teamlapen/werewolves/mixin/SmithingTemplateItemAccessor", "getEmptySlotLeggings",
                "()Lnet/minecraft/resources/Identifier;",
                Opcodes.INVOKESTATIC,
                vb, "smithingEmptySlotLeggings", "()Lnet/minecraft/resources/Identifier;", false
        );
        registerMethod(
                "de/teamlapen/werewolves/mixin/SmithingTemplateItemAccessor", "getEmptySlotBoots",
                "()Lnet/minecraft/resources/Identifier;",
                Opcodes.INVOKESTATIC,
                vb, "smithingEmptySlotBoots", "()Lnet/minecraft/resources/Identifier;", false
        );
        registerMethod(
                "de/teamlapen/werewolves/mixin/VanillaBlockLootAccessor", "getEXPLOSION_RESISTANT",
                "()Ljava/util/Set;",
                Opcodes.INVOKESTATIC,
                vb, "vanillaExplosionResistant", "()Ljava/util/Set;", false
        );

        // KeyDispatchDataCodec 1.20.1 Codec -> MapCodec adapter
        String kddcShim = "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge$KeyDispatchDataCodec";
        for (String kddcOwner : new String[]{"net/minecraft/util/KeyDispatchDataCodec", kddcShim}) {
            registerMethod(
                    kddcOwner, "codec",
                    "()Lcom/mojang/serialization/Codec;",
                    Opcodes.INVOKEVIRTUAL,
                    kddcShim, "legacyCodec",
                    "()Lcom/mojang/serialization/Codec;",
                    false
            );
            registerMethod(
                    kddcOwner, "f_216232_",
                    "()Lcom/mojang/serialization/Codec;",
                    Opcodes.INVOKEVIRTUAL,
                    kddcShim, "legacyCodec",
                    "()Lcom/mojang/serialization/Codec;",
                    false
            );
        }

        // PlacementUtils.filtered -> LegacyWorldgenAndDataBridge.placementFiltered
        String wgBridge = "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge";
        String filteredTargetDesc = "(Lnet/minecraft/world/level/levelgen/feature/Feature;L" + wgBridge + "$FeatureConfiguration;Lnet/minecraft/world/level/levelgen/blockpredicates/BlockPredicate;)Lnet/minecraft/core/Holder;";
        registerMethod(
                "net/minecraft/data/worldgen/placement/PlacementUtils", "filtered",
                filteredTargetDesc,
                Opcodes.INVOKESTATIC,
                wgBridge, "placementFiltered",
                filteredTargetDesc,
                false
        );
        registerMethod(
                "net/minecraft/data/worldgen/placement/PlacementUtils", "filtered",
                "(Lnet/minecraft/world/level/levelgen/feature/Feature;Lnet/minecraft/world/level/levelgen/feature/configurations/FeatureConfiguration;Lnet/minecraft/world/level/levelgen/blockpredicates/BlockPredicate;)Lnet/minecraft/core/Holder;",
                Opcodes.INVOKESTATIC,
                wgBridge, "placementFiltered",
                filteredTargetDesc,
                false
        );

        // BlockSetType 1.20.x 11-arg ctor -> 26.3 14-arg factory
        String blockSetCtorDesc = "(Ljava/lang/String;ZLnet/minecraft/world/level/block/SoundType;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;)V";
        String blockSetFactoryDesc = "(Ljava/lang/String;ZLnet/minecraft/world/level/block/SoundType;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;)Lnet/minecraft/world/level/block/state/properties/BlockSetType;";
        registerConstructorFactory(
                "net/minecraft/world/level/block/state/properties/BlockSetType",
                blockSetCtorDesc,
                wgBridge, "createBlockSetType",
                blockSetFactoryDesc
        );

        // Forward Block$Properties legacy aliases (1.16.5/Fabric) to LegacyToolAndArmorItems id-injected builders
        String toolsBridge = "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems";
        String blockPropsDesc = "Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;";
        String blockBehaviourDesc = "Lnet/minecraft/world/level/block/state/BlockBehaviour;";
        registerMethod("net/minecraft/world/level/block/Block$Properties", "of", "()" + blockPropsDesc, Opcodes.INVOKESTATIC, toolsBridge, "createBlockProperties", "()" + blockPropsDesc, false);
        registerMethod("net/minecraft/world/level/block/Block$Properties", "ofFullCopy", "(" + blockBehaviourDesc + ")" + blockPropsDesc, Opcodes.INVOKESTATIC, toolsBridge, "createBlockPropertiesCopy", "(" + blockBehaviourDesc + ")" + blockPropsDesc, false);
        registerMethod("net/minecraft/world/level/block/Block$Properties", "ofLegacyCopy", "(" + blockBehaviourDesc + ")" + blockPropsDesc, Opcodes.INVOKESTATIC, toolsBridge, "createBlockPropertiesLegacyCopy", "(" + blockBehaviourDesc + ")" + blockPropsDesc, false);

        // Registry.getHolder -> getRegistryHolder / getRegistryHolderById (MC 26.3 Registry.get)
        String capBridge = "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge";
        registerMethod(
                "net/minecraft/core/Registry", "getHolder",
                "(Lnet/minecraft/resources/ResourceKey;)Ljava/util/Optional;",
                Opcodes.INVOKESTATIC,
                capBridge, "getRegistryHolder",
                "(Lnet/minecraft/core/Registry;Lnet/minecraft/resources/ResourceKey;)Ljava/util/Optional;",
                false
        );
        registerMethod(
                "net/minecraft/core/Registry", "getHolder",
                "(Lnet/minecraft/resources/Identifier;)Ljava/util/Optional;",
                Opcodes.INVOKESTATIC,
                capBridge, "getRegistryHolderById",
                "(Lnet/minecraft/core/Registry;Lnet/minecraft/resources/Identifier;)Ljava/util/Optional;",
                false
        );

        // BlockBehaviour$Properties.lootFrom & dropsLike Forge extensions
        for (String propsOwner : new String[]{
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties",
                "net/minecraft/world/level/block/Block$Properties"
        }) {
            registerMethod(
                    propsOwner, "lootFrom",
                    "(Ljava/util/function/Supplier;)" + blockPropsDesc,
                    Opcodes.INVOKESTATIC,
                    capBridge, "blockPropsLootFrom",
                    "(" + blockPropsDesc + "Ljava/util/function/Supplier;)" + blockPropsDesc,
                    false
            );
            registerMethod(
                    propsOwner, "dropsLike",
                    "(Lnet/minecraft/world/level/block/Block;)" + blockPropsDesc,
                    Opcodes.INVOKESTATIC,
                    capBridge, "blockPropsDropsLike",
                    "(" + blockPropsDesc + "Lnet/minecraft/world/level/block/Block;)" + blockPropsDesc,
                    false
            );
        }

        // Codec.unit(Supplier/Object) -> MapCodec.unit(...).codec() (DFU 10 compat)
        String typesBridge = "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge";
        registerMethod(
                "com/mojang/serialization/Codec", "unit",
                "(Ljava/util/function/Supplier;)Lcom/mojang/serialization/Codec;",
                Opcodes.INVOKESTATIC,
                typesBridge, "codecUnit",
                "(Ljava/util/function/Supplier;)Lcom/mojang/serialization/Codec;",
                false
        );
        registerMethod(
                "com/mojang/serialization/Codec", "unit",
                "(Ljava/lang/Object;)Lcom/mojang/serialization/Codec;",
                Opcodes.INVOKESTATIC,
                typesBridge, "codecUnit",
                "(Ljava/lang/Object;)Lcom/mojang/serialization/Codec;",
                false
        );

        // GameRules.register -> LegacyFabricApiBridge$GameRuleRegistry.register
        registerMethod(
                "net/minecraft/world/level/gamerules/GameRules", "register",
                "(Ljava/lang/String;Lnet/minecraft/world/level/gamerules/GameRuleCategory;L" + wgBridge + "$GameRulesType;)Lnet/minecraft/world/level/gamerules/GameRule;",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/fabric/LegacyFabricApiBridge$GameRuleRegistry", "register",
                "(Ljava/lang/String;Lnet/minecraft/world/level/gamerules/GameRuleCategory;L" + wgBridge + "$GameRulesType;)Lnet/minecraft/world/level/gamerules/GameRule;",
                false
        );

        // WolfModel.createBodyLayer() -> AdultWolfModel LayerDefinition
        String clientShims = "io/github/mcbridge/shim/mc/LegacyClientShims";
        for (String wolfOwner : new String[]{
                "net/minecraft/client/model/animal/wolf/WolfModel",
                "net/minecraft/client/model/WolfModel"
        }) {
            registerMethod(
                    wolfOwner, "createBodyLayer",
                    "()Lnet/minecraft/client/model/geom/builders/LayerDefinition;",
                    Opcodes.INVOKESTATIC,
                    clientShims, "wolfCreateBodyLayer",
                    "()Lnet/minecraft/client/model/geom/builders/LayerDefinition;",
                    false
            );
        }

        // FenceGateBlock(Properties, SoundEvent, SoundEvent) & MushroomBlock(Properties, ResourceKey)
        registerConstructorFactory(
                "net/minecraft/world/level/block/FenceGateBlock",
                "(" + blockPropsDesc + "Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;)V",
                wgBridge, "createFenceGateBlock",
                "(" + blockPropsDesc + "Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;)Lnet/minecraft/world/level/block/FenceGateBlock;"
        );
        registerConstructorFactory(
                "net/minecraft/world/level/block/MushroomBlock",
                "(" + blockPropsDesc + "Lnet/minecraft/resources/ResourceKey;)V",
                wgBridge, "createMushroomBlock",
                "(" + blockPropsDesc + "Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/world/level/block/MushroomBlock;"
        );

        // AttributeModifier$Operation enum renames (1.20.x -> 1.21+/26.3)
        String attrOp = "net/minecraft/world/entity/ai/attributes/AttributeModifier$Operation";
        String attrOpDesc = "L" + attrOp + ";";
        registerField(attrOp, "ADDITION", attrOpDesc, attrOp, "ADD_VALUE", attrOpDesc);
        registerField(attrOp, "MULTIPLY_BASE", attrOpDesc, attrOp, "ADD_MULTIPLIED_BASE", attrOpDesc);
        registerField(attrOp, "MULTIPLY_TOTAL", attrOpDesc, attrOp, "ADD_MULTIPLIED_TOTAL", attrOpDesc);

        // BoatItem(boolean, Boat.Type, Item.Properties) -> 26.3 BoatItem(EntityType, Item.Properties)
        String itemPropsDesc = "Lnet/minecraft/world/item/Item$Properties;";
        String bridgeBoatTypeDesc = "L" + wgBridge + "$BoatType;";
        String vanillaBoatTypeDesc = "Lnet/minecraft/world/entity/vehicle/Boat$Type;";
        registerConstructorFactory(
                "net/minecraft/world/item/BoatItem",
                "(Z" + bridgeBoatTypeDesc + itemPropsDesc + ")V",
                wgBridge, "createBoatItem",
                "(Z" + bridgeBoatTypeDesc + itemPropsDesc + ")Lnet/minecraft/world/item/BoatItem;"
        );
        registerConstructorFactory(
                "net/minecraft/world/item/BoatItem",
                "(Z" + vanillaBoatTypeDesc + itemPropsDesc + ")V",
                wgBridge, "createBoatItem",
                "(Z" + bridgeBoatTypeDesc + itemPropsDesc + ")Lnet/minecraft/world/item/BoatItem;"
        );
        registerConstructorFactory(
                "net/minecraft/world/item/BoatItem",
                "(" + bridgeBoatTypeDesc + itemPropsDesc + "Z)V",
                wgBridge, "createBoatItem",
                "(" + bridgeBoatTypeDesc + itemPropsDesc + "Z)Lnet/minecraft/world/item/BoatItem;"
        );
        registerConstructorFactory(
                "net/minecraft/world/item/BoatItem",
                "(" + vanillaBoatTypeDesc + itemPropsDesc + "Z)V",
                wgBridge, "createBoatItem",
                "(" + bridgeBoatTypeDesc + itemPropsDesc + "Z)Lnet/minecraft/world/item/BoatItem;"
        );

        // Legacy AttributeModifier constructors -> 26.3 AttributeModifier(Identifier, double, Operation)
        String attrMod = "net/minecraft/world/entity/ai/attributes/AttributeModifier";
        registerConstructorFactory(
                attrMod,
                "(Ljava/util/UUID;Ljava/lang/String;D" + attrOpDesc + ")V",
                typesBridge, "createAttributeModifier",
                "(Ljava/util/UUID;Ljava/lang/String;D" + attrOpDesc + ")L" + attrMod + ";"
        );
        registerConstructorFactory(
                attrMod,
                "(Ljava/util/UUID;Ljava/util/function/Supplier;D" + attrOpDesc + ")V",
                typesBridge, "createAttributeModifier",
                "(Ljava/util/UUID;Ljava/util/function/Supplier;D" + attrOpDesc + ")L" + attrMod + ";"
        );
        registerConstructorFactory(
                attrMod,
                "(Ljava/lang/String;D" + attrOpDesc + ")V",
                typesBridge, "createAttributeModifier",
                "(Ljava/lang/String;D" + attrOpDesc + ")L" + attrMod + ";"
        );

        // Legacy SmithingTemplateItem constructors -> 26.3 SmithingTemplateItem(..., Item.Properties)
        String smithingItem = "net/minecraft/world/item/SmithingTemplateItem";
        String compDesc = "Lnet/minecraft/network/chat/Component;";
        String ffArrDesc = "[Lnet/minecraft/world/flag/FeatureFlag;";
        registerConstructorFactory(
                smithingItem,
                "(" + compDesc.repeat(5) + "Ljava/util/List;Ljava/util/List;" + ffArrDesc + ")V",
                typesBridge, "createSmithingTemplateItem",
                "(" + compDesc.repeat(5) + "Ljava/util/List;Ljava/util/List;" + ffArrDesc + ")L" + smithingItem + ";"
        );
        registerConstructorFactory(
                smithingItem,
                "(" + compDesc.repeat(5) + "Ljava/util/List;Ljava/util/List;)V",
                typesBridge, "createSmithingTemplateItem",
                "(" + compDesc.repeat(5) + "Ljava/util/List;Ljava/util/List;)L" + smithingItem + ";"
        );
        registerConstructorFactory(
                smithingItem,
                "(" + compDesc.repeat(4) + "Ljava/util/List;Ljava/util/List;" + ffArrDesc + ")V",
                typesBridge, "createSmithingTemplateItem",
                "(" + compDesc.repeat(4) + "Ljava/util/List;Ljava/util/List;" + ffArrDesc + ")L" + smithingItem + ";"
        );

        // CauldronInteraction.newInteractionMap() -> bridge OpenHashMap / Map helpers
        registerMethod(
                "net/minecraft/core/cauldron/CauldronInteraction", "newInteractionMap",
                "()Lit/unimi/dsi/fastutil/objects/Object2ObjectOpenHashMap;",
                Opcodes.INVOKESTATIC,
                wgBridge, "newCauldronInteractionOpenHashMap",
                "()Lit/unimi/dsi/fastutil/objects/Object2ObjectOpenHashMap;",
                false
        );
        registerMethod(
                "net/minecraft/core/cauldron/CauldronInteraction", "newInteractionMap",
                "()Ljava/util/Map;",
                Opcodes.INVOKESTATIC,
                wgBridge, "newCauldronInteractionMap",
                "()Ljava/util/Map;",
                false
        );

        // SaplingBlock(AbstractTreeGrower, Properties) -> LegacySaplingBlock factory
        String saplingCls = "net/minecraft/world/level/block/SaplingBlock";
        registerConstructorFactory(
                saplingCls,
                "(L" + wgBridge + "$AbstractTreeGrower;" + blockPropsDesc + ")V",
                wgBridge, "createSaplingBlock",
                "(L" + wgBridge + "$AbstractTreeGrower;" + blockPropsDesc + ")L" + saplingCls + ";"
        );
        registerConstructorFactory(
                saplingCls,
                "(Lnet/minecraft/world/level/block/grower/AbstractTreeGrower;" + blockPropsDesc + ")V",
                wgBridge, "createSaplingBlock",
                "(L" + wgBridge + "$AbstractTreeGrower;" + blockPropsDesc + ")L" + saplingCls + ";"
        );

        // SandBlock(int, Properties) -> ColorRGBA factory & LegacySandBlock
        String sandCls = "net/minecraft/world/level/block/SandBlock";
        registerConstructorFactory(
                sandCls,
                "(I" + blockPropsDesc + ")V",
                wgBridge, "createSandBlock",
                "(I" + blockPropsDesc + ")L" + sandCls + ";"
        );

        // ButtonBlock 4-arg legacy constructors -> 26.3 3-arg ButtonBlock
        String buttonCls = "net/minecraft/world/level/block/ButtonBlock";
        String bstDesc = "Lnet/minecraft/world/level/block/state/properties/BlockSetType;";
        registerConstructorFactory(
                buttonCls,
                "(" + blockPropsDesc + bstDesc + "IZ)V",
                wgBridge, "createButtonBlock",
                "(" + blockPropsDesc + bstDesc + "IZ)L" + buttonCls + ";"
        );
        registerConstructorFactory(
                buttonCls,
                "(" + bstDesc + "IZ" + blockPropsDesc + ")V",
                wgBridge, "createButtonBlock",
                "(" + bstDesc + "IZ" + blockPropsDesc + ")L" + buttonCls + ";"
        );

        // BlockBehaviour$Properties.hasPostProcess & emissiveRendering (StatePredicate -> 26.3 PostProcess/Predicate)
        String statePredDesc = "Lnet/minecraft/world/level/block/state/BlockBehaviour$StatePredicate;";
        for (String propsOwner : new String[]{
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties",
                "net/minecraft/world/level/block/Block$Properties"
        }) {
            registerMethod(
                    propsOwner, "hasPostProcess",
                    "(" + statePredDesc + ")" + blockPropsDesc,
                    Opcodes.INVOKESTATIC,
                    wgBridge, "blockPropsHasPostProcess",
                    "(" + blockPropsDesc + statePredDesc + ")" + blockPropsDesc,
                    false
            );
            registerMethod(
                    propsOwner, "emissiveRendering",
                    "(" + statePredDesc + ")" + blockPropsDesc,
                    Opcodes.INVOKESTATIC,
                    wgBridge, "blockPropsEmissiveRendering",
                    "(" + blockPropsDesc + statePredDesc + ")" + blockPropsDesc,
                    false
            );
        }

        // FenceGateBlock(Properties, WoodType), TrapDoorBlock, DoorBlock, PressurePlateBlock legacy constructors
        String woodTypeDesc = "Lnet/minecraft/world/level/block/state/properties/WoodType;";
        registerConstructorFactory(
                "net/minecraft/world/level/block/FenceGateBlock",
                "(" + blockPropsDesc + woodTypeDesc + ")V",
                wgBridge, "createFenceGateBlock",
                "(" + blockPropsDesc + woodTypeDesc + ")Lnet/minecraft/world/level/block/FenceGateBlock;"
        );
        registerConstructorFactory(
                "net/minecraft/world/level/block/TrapDoorBlock",
                "(" + blockPropsDesc + bstDesc + ")V",
                wgBridge, "createTrapDoorBlock",
                "(" + blockPropsDesc + bstDesc + ")Lnet/minecraft/world/level/block/TrapDoorBlock;"
        );
        registerConstructorFactory(
                "net/minecraft/world/level/block/DoorBlock",
                "(" + blockPropsDesc + bstDesc + ")V",
                wgBridge, "createDoorBlock",
                "(" + blockPropsDesc + bstDesc + ")Lnet/minecraft/world/level/block/DoorBlock;"
        );
        String sensBridgeDesc = "L" + wgBridge + "$PressurePlateSensitivity;";
        String sensVanillaDesc = "Lnet/minecraft/world/level/block/PressurePlateBlock$Sensitivity;";
        registerConstructorFactory(
                "net/minecraft/world/level/block/PressurePlateBlock",
                "(" + sensBridgeDesc + blockPropsDesc + bstDesc + ")V",
                wgBridge, "createPressurePlateBlock",
                "(" + sensBridgeDesc + blockPropsDesc + bstDesc + ")Lnet/minecraft/world/level/block/PressurePlateBlock;"
        );
        registerConstructorFactory(
                "net/minecraft/world/level/block/PressurePlateBlock",
                "(" + sensVanillaDesc + blockPropsDesc + bstDesc + ")V",
                wgBridge, "createPressurePlateBlock",
                "(" + sensBridgeDesc + blockPropsDesc + bstDesc + ")Lnet/minecraft/world/level/block/PressurePlateBlock;"
        );

        // ParticleRenderType 1.20.x/1.21.x interface -> LegacyParticleRenderType
        String prt = "net/minecraft/client/particle/ParticleRenderType";
        String legacyPrtType = "io/github/mcbridge/shim/mc/LegacyClientShims$LegacyParticleRenderType";
        String legacyPrtDesc = "L" + legacyPrtType + ";";
        String prtDesc = "L" + prt + ";";
        registerClass(prt, legacyPrtType);
        for (String prtConst : new String[]{
                "TERRAIN_SHEET", "PARTICLE_SHEET_OPAQUE", "PARTICLE_SHEET_TRANSLUCENT",
                "PARTICLE_SHEET_LIT", "CUSTOM", "NO_RENDER", "SINGLE_QUADS", "ITEM_PICKUP", "ELDER_GUARDIANS"
        }) {
            registerField(prt, prtConst, prtDesc, legacyPrtType, prtConst, legacyPrtDesc);
            registerField(legacyPrtType, prtConst, prtDesc, legacyPrtType, prtConst, legacyPrtDesc);
            registerField(legacyPrtType, prtConst, legacyPrtDesc, legacyPrtType, prtConst, legacyPrtDesc);
        }

        // ResourceMetadata.getSection(MetadataSectionSerializer) -> safeGetMetadataSection
        String resMeta = "net/minecraft/server/packs/resources/ResourceMetadata";
        registerMethod(
                resMeta, "getSection",
                "(Lnet/minecraft/server/packs/metadata/MetadataSectionSerializer;)Ljava/util/Optional;",
                Opcodes.INVOKESTATIC,
                wgBridge, "safeGetMetadataSection",
                "(L" + resMeta + ";Ljava/lang/Object;)Ljava/util/Optional;",
                false
        );
        registerMethod(
                resMeta, "getSection",
                "(L" + wgBridge + "$LegacyMetadataSectionSerializer;)Ljava/util/Optional;",
                Opcodes.INVOKESTATIC,
                wgBridge, "safeGetMetadataSection",
                "(L" + resMeta + ";Ljava/lang/Object;)Ljava/util/Optional;",
                false
        );

        // StructurePlacement.placementCodec -> LegacyAbstractStructurePlacement.placementCodec
        String structPlacement = "net/minecraft/world/level/levelgen/structure/placement/StructurePlacement";
        String legacyPlacement = wgBridge + "$LegacyAbstractStructurePlacement";
        String rcbInst = "Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;";
        String p5Ret = "Lcom/mojang/datafixers/Products$P5;";
        for (String pcName : new String[]{"placementCodec", "method_40162", "m_205003_"}) {
            registerMethod(
                    structPlacement, pcName, "(" + rcbInst + ")" + p5Ret,
                    Opcodes.INVOKESTATIC, legacyPlacement, "placementCodec", "(" + rcbInst + ")" + p5Ret, false
            );
            registerMethod(
                    legacyPlacement, pcName, "(" + rcbInst + ")" + p5Ret,
                    Opcodes.INVOKESTATIC, legacyPlacement, "placementCodec", "(" + rcbInst + ")" + p5Ret, false
            );
        }

        // Duplicate-safe StateDefinition$Builder.add(Property...)
        String sdb = "net/minecraft/world/level/block/state/StateDefinition$Builder";
        String propArr = "[Lnet/minecraft/world/level/block/state/properties/Property;";
        registerMethod(
                sdb, "add", "(" + propArr + ")L" + sdb + ";",
                Opcodes.INVOKESTATIC,
                wgBridge, "safeStateDefAdd", "(L" + sdb + ";" + propArr + ")L" + sdb + ";",
                false
        );

        // FlowerBlock legacy constructors
        String flowerCls = "net/minecraft/world/level/block/FlowerBlock";
        registerConstructorFactory(
                flowerCls,
                "(Ljava/util/function/Supplier;I" + blockPropsDesc + ")V",
                wgBridge, "createFlowerBlock",
                "(Ljava/util/function/Supplier;I" + blockPropsDesc + ")L" + flowerCls + ";"
        );
        registerConstructorFactory(
                flowerCls,
                "(Lnet/minecraft/world/effect/MobEffect;I" + blockPropsDesc + ")V",
                wgBridge, "createFlowerBlock",
                "(Lnet/minecraft/world/effect/MobEffect;I" + blockPropsDesc + ")L" + flowerCls + ";"
        );
        registerConstructorFactory(
                flowerCls,
                "(Lnet/minecraft/core/Holder;I" + blockPropsDesc + ")V",
                wgBridge, "createFlowerBlock",
                "(Lnet/minecraft/core/Holder;I" + blockPropsDesc + ")L" + flowerCls + ";"
        );

        // Standing/Wall/Hanging SignBlock(Properties, WoodType) -> 26.3 (WoodType, Properties)
        for (String[] signSpec : new String[][]{
                {"net/minecraft/world/level/block/StandingSignBlock", "createStandingSignBlock"},
                {"net/minecraft/world/level/block/WallSignBlock", "createWallSignBlock"},
                {"net/minecraft/world/level/block/CeilingHangingSignBlock", "createCeilingHangingSignBlock"},
                {"net/minecraft/world/level/block/WallHangingSignBlock", "createWallHangingSignBlock"}
        }) {
            registerConstructorFactory(
                    signSpec[0],
                    "(" + blockPropsDesc + woodTypeDesc + ")V",
                    wgBridge, signSpec[1],
                    "(" + blockPropsDesc + woodTypeDesc + ")L" + signSpec[0] + ";"
            );
        }

        String stairCls = "net/minecraft/world/level/block/StairBlock";
        registerConstructorFactory(
                stairCls,
                "(Ljava/util/function/Supplier;" + blockPropsDesc + ")V",
                wgBridge, "createStairBlock",
                "(Ljava/util/function/Supplier;" + blockPropsDesc + ")L" + stairCls + ";"
        );

        String mobBucketCls = "net/minecraft/world/item/MobBucketItem";
        registerConstructorFactory(
                mobBucketCls,
                "(Ljava/util/function/Supplier;Ljava/util/function/Supplier;Ljava/util/function/Supplier;Lnet/minecraft/world/item/Item$Properties;)V",
                wgBridge, "createMobBucketItem",
                "(Ljava/util/function/Supplier;Ljava/util/function/Supplier;Ljava/util/function/Supplier;Lnet/minecraft/world/item/Item$Properties;)L" + mobBucketCls + ";"
        );

        String mobEffectInstCls = "net/minecraft/world/effect/MobEffectInstance";
        String mobEffectDesc = "Lnet/minecraft/world/effect/MobEffect;";
        String mobEffectInstRet = "L" + mobEffectInstCls + ";";
        for (String params : new String[]{
                mobEffectDesc,
                mobEffectDesc + "I",
                mobEffectDesc + "II",
                mobEffectDesc + "IIZZ",
                mobEffectDesc + "IIZZZ"
        }) {
            registerConstructorFactory(
                    mobEffectInstCls, "(" + params + ")V",
                    wgBridge, "createMobEffectInstance", "(" + params + ")" + mobEffectInstRet
            );
        }

        registerMethod(
                "net/minecraft/world/effect/MobEffect", "addAttributeModifier",
                "(Lnet/minecraft/world/entity/ai/attributes/Attribute;Ljava/lang/String;DLnet/minecraft/world/entity/ai/attributes/AttributeModifier$Operation;)Lnet/minecraft/world/effect/MobEffect;",
                Opcodes.INVOKESTATIC,
                wgBridge, "addEffectAttributeModifier",
                "(Lnet/minecraft/world/effect/MobEffect;Lnet/minecraft/world/entity/ai/attributes/Attribute;Ljava/lang/String;DLnet/minecraft/world/entity/ai/attributes/AttributeModifier$Operation;)Lnet/minecraft/world/effect/MobEffect;",
                false
        );

        registerMethod(
                "net/minecraft/util/ExtraCodecs", "lazyInitializedCodec",
                "(Ljava/util/function/Supplier;)Lcom/mojang/serialization/Codec;",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge", "lazyInitializedCodec",
                "(Ljava/util/function/Supplier;)Lcom/mojang/serialization/Codec;",
                false
        );

        String sheetsCls = "net/minecraft/client/renderer/Sheets";
        String cliShims = "io/github/mcbridge/shim/mc/LegacyClientShims";
        String materialDesc = "Lio/github/mcbridge/shim/mc/LegacyClientShims$Material;";
        registerField(sheetsCls, "SIGN_MATERIALS", "Ljava/util/Map;", cliShims, "SIGN_MATERIALS", "Ljava/util/Map;");
        registerField(sheetsCls, "HANGING_SIGN_MATERIALS", "Ljava/util/Map;", cliShims, "HANGING_SIGN_MATERIALS", "Ljava/util/Map;");
        registerField(sheetsCls, "ARMOR_TRIMS_SHEET", "Lnet/minecraft/resources/Identifier;", cliShims, "ARMOR_TRIMS_SHEET", "Lnet/minecraft/resources/Identifier;");
        registerField(sheetsCls, "ARMOR_TRIMS_SHEET", "Lnet/minecraft/resources/ResourceLocation;", cliShims, "ARMOR_TRIMS_SHEET", "Lnet/minecraft/resources/Identifier;");
        for (String sheetMethod : new String[]{
                "createSignMaterial", "getSignMaterial",
                "createHangingSignMaterial", "getHangingSignMaterial"
        }) {
            registerMethod(
                    sheetsCls, sheetMethod,
                    "(" + woodTypeDesc + ")" + materialDesc,
                    Opcodes.INVOKESTATIC,
                    cliShims, sheetMethod,
                    "(" + woodTypeDesc + ")" + materialDesc,
                    false
            );
        }

        registerMethod(
                "net/minecraft/client/Minecraft",
                "getResourcePackRepository",
                "()Lnet/minecraft/server/packs/repository/PackRepository;",
                Opcodes.INVOKESTATIC,
                cliShims,
                "getResourcePackRepository",
                "(Lnet/minecraft/client/Minecraft;)Lnet/minecraft/server/packs/repository/PackRepository;",
                false
        );
        registerMethod(
                "net/minecraft/client/Minecraft",
                "getMainRenderTarget",
                "()Lcom/mojang/blaze3d/pipeline/RenderTarget;",
                Opcodes.INVOKESTATIC,
                cliShims,
                "getMainRenderTarget",
                "(Lnet/minecraft/client/Minecraft;)Lcom/mojang/blaze3d/pipeline/RenderTarget;",
                false
        );
        registerMethod(
                "com/mojang/blaze3d/pipeline/RenderTarget",
                "bindWrite",
                "(Z)V",
                Opcodes.INVOKESTATIC,
                cliShims,
                "bindRenderTargetWrite",
                "(Lcom/mojang/blaze3d/pipeline/RenderTarget;Z)V",
                false
        );
        registerMethod(
                "net/minecraft/client/resources/model/ModelManager",
                "getAtlas",
                "(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/texture/TextureAtlas;",
                Opcodes.INVOKESTATIC,
                cliShims,
                "getModelManagerAtlas",
                "(Lnet/minecraft/client/resources/model/ModelManager;Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/texture/TextureAtlas;",
                false
        );

        registerClass("net/minecraft/world/level/levelgen/structure/templatesystem/StructureProcessorType", wgBridge + "$StructureProcessorType");

        String capCls2 = "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge";
        registerMethod(
                "net/minecraft/world/entity/EntityType$Builder", "immuneTo",
                "([Lnet/minecraft/world/level/block/Block;)Lnet/minecraft/world/entity/EntityType$Builder;",
                Opcodes.INVOKESTATIC,
                capCls2, "immuneTo",
                "(Lnet/minecraft/world/entity/EntityType$Builder;[Lnet/minecraft/world/level/block/Block;)Lnet/minecraft/world/entity/EntityType$Builder;",
                false
        );

        String blockDesc = "Lnet/minecraft/world/level/block/Block;";
        String dirDesc = "Lnet/minecraft/core/Direction;";
        String codecDesc = "Lcom/mojang/serialization/Codec;";
        String standingWallCls = "net/minecraft/world/item/StandingAndWallBlockItem";
        registerConstructorFactory(
                standingWallCls,
                "(" + blockDesc + blockDesc + itemPropsDesc + dirDesc + ")V",
                wgBridge, "createStandingAndWallBlockItem",
                "(" + blockDesc + blockDesc + itemPropsDesc + dirDesc + ")L" + standingWallCls + ";"
        );

        for (String[] placerSpec : new String[][]{
                {"net/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacerType", "createTrunkPlacerType"},
                {"net/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacerType", "createFoliagePlacerType"},
                {"net/minecraft/world/level/levelgen/feature/treedecorators/TreeDecoratorType", "createTreeDecoratorType"},
                {"net/minecraft/world/level/levelgen/feature/rootplacers/RootPlacerType", "createRootPlacerType"}
        }) {
            registerConstructorFactory(
                    placerSpec[0], "(Lcom/mojang/serialization/Codec;)V",
                    wgBridge, placerSpec[1], "(Lcom/mojang/serialization/Codec;)L" + placerSpec[0] + ";"
            );
        }

        String intProvCls = "net/minecraft/util/valueproviders/IntProvider";
        String intProvsCls = "net/minecraft/util/valueproviders/IntProviders";
        for (String field : new String[]{"CODEC", "NON_NEGATIVE_CODEC", "POSITIVE_CODEC"}) {
            registerField(intProvCls, field, codecDesc, intProvsCls, field, codecDesc);
        }
        registerMethod(
                intProvCls, "codec", "(II)" + codecDesc,
                Opcodes.INVOKESTATIC, intProvsCls, "codec", "(II)" + codecDesc, false
        );
        registerMethod(
                intProvCls, "validateCodec", "(II" + codecDesc + ")" + codecDesc,
                Opcodes.INVOKESTATIC, intProvsCls, "validateCodec", "(II" + codecDesc + ")" + codecDesc, false
        );
        registerMethod(
                intProvCls, "sample", "(Lnet/minecraft/util/RandomSource;)I",
                Opcodes.INVOKEINTERFACE, intProvCls, "sample", "(Lnet/minecraft/util/RandomSource;)I", true
        );
        registerMethod(
                intProvCls, "getMinValue", "()I",
                Opcodes.INVOKEINTERFACE, intProvCls, "minInclusive", "()I", true
        );
        registerMethod(
                intProvCls, "getMaxValue", "()I",
                Opcodes.INVOKEINTERFACE, intProvCls, "maxInclusive", "()I", true
        );

        String floatProvCls = "net/minecraft/util/valueproviders/FloatProvider";
        String floatProvsCls = "net/minecraft/util/valueproviders/FloatProviders";
        registerField(floatProvCls, "CODEC", codecDesc, floatProvsCls, "CODEC", codecDesc);
        registerMethod(
                floatProvCls, "codec", "(FF)" + codecDesc,
                Opcodes.INVOKESTATIC, floatProvsCls, "codec", "(FF)" + codecDesc, false
        );
        registerMethod(
                floatProvCls, "codec", "(F)" + codecDesc,
                Opcodes.INVOKESTATIC, floatProvsCls, "codec", "(F)" + codecDesc, false
        );
        registerMethod(
                floatProvCls, "createValidatedCodec", "(FF)" + codecDesc,
                Opcodes.INVOKESTATIC, floatProvsCls, "codec", "(FF)" + codecDesc, false
        );
        registerMethod(
                floatProvCls, "sample", "(Lnet/minecraft/util/RandomSource;)F",
                Opcodes.INVOKEINTERFACE, floatProvCls, "sample", "(Lnet/minecraft/util/RandomSource;)F", true
        );
        registerMethod(
                floatProvCls, "getMinValue", "()F",
                Opcodes.INVOKEINTERFACE, floatProvCls, "min", "()F", true
        );
        registerMethod(
                floatProvCls, "getMaxValue", "()F",
                Opcodes.INVOKEINTERFACE, floatProvCls, "max", "()F", true
        );
        registerMethod(
                "net/minecraft/advancements/triggers/CriteriaTriggers", "register",
                "(Lnet/minecraft/advancements/triggers/CriterionTrigger;)Lnet/minecraft/advancements/triggers/CriterionTrigger;",
                Opcodes.INVOKESTATIC, wgBridge, "registerCriterionTrigger",
                "(Lnet/minecraft/advancements/triggers/CriterionTrigger;)Lnet/minecraft/advancements/triggers/CriterionTrigger;",
                false
        );
        registerMethod(
                "net/minecraft/world/item/SpawnEggItem", "byId",
                "(Lnet/minecraft/world/entity/EntityType;)Lnet/minecraft/world/item/SpawnEggItem;",
                Opcodes.INVOKESTATIC, toolsBridge, "spawnEggById",
                "(Lnet/minecraft/world/entity/EntityType;)Lnet/minecraft/world/item/SpawnEggItem;",
                false
        );
        registerMethod(
                "net/minecraft/world/item/SpawnEggItem", "getType",
                "(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/entity/EntityType;",
                Opcodes.INVOKESTATIC, toolsBridge, "getSpawnEggType",
                "(Lnet/minecraft/world/item/SpawnEggItem;Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/entity/EntityType;",
                false
        );
        registerMethod(
                "net/minecraft/world/item/SpawnEggItem", "getColor",
                "(I)I",
                Opcodes.INVOKESTATIC, toolsBridge, "getSpawnEggColor",
                "(Lnet/minecraft/world/item/SpawnEggItem;I)I",
                false
        );
        registerField(
                "net/minecraft/core/registries/BuiltInRegistries", "CARVER", "Lnet/minecraft/core/Registry;",
                wgBridge, "CARVER_BUILTIN_REGISTRY", "Lnet/minecraft/core/Registry;"
        );
        String paintingCls = "net/minecraft/world/entity/decoration/painting/PaintingVariant";
        registerConstructorFactory(
                paintingCls, "(II)V",
                wgBridge, "createPaintingVariant", "(II)L" + paintingCls + ";"
        );
        registerMethod(paintingCls, "getWidth", "()I", Opcodes.INVOKEVIRTUAL, paintingCls, "width", "()I", false);
        registerMethod(paintingCls, "getHeight", "()I", Opcodes.INVOKEVIRTUAL, paintingCls, "height", "()I", false);

        String attrBuilderCls = "net/minecraft/world/entity/ai/attributes/AttributeSupplier$Builder";
        String attrCls = "net/minecraft/world/entity/ai/attributes/Attribute";
        registerMethod(
                attrBuilderCls, "add",
                "(L" + attrCls + ";)L" + attrBuilderCls + ";",
                Opcodes.INVOKESTATIC, wgBridge, "addAttributeToBuilder",
                "(L" + attrBuilderCls + ";L" + attrCls + ";)L" + attrBuilderCls + ";",
                false
        );
        registerMethod(
                attrBuilderCls, "add",
                "(L" + attrCls + ";D)L" + attrBuilderCls + ";",
                Opcodes.INVOKESTATIC, wgBridge, "addAttributeToBuilder",
                "(L" + attrBuilderCls + ";L" + attrCls + ";D)L" + attrBuilderCls + ";",
                false
        );

        String potionCls = "net/minecraft/world/item/alchemy/Potion";
        registerConstructorFactory(potionCls, "()V", wgBridge, "createPotion", "()L" + potionCls + ";");
        registerConstructorFactory(
                potionCls, "([Lnet/minecraft/world/effect/MobEffectInstance;)V",
                wgBridge, "createPotion", "([Lnet/minecraft/world/effect/MobEffectInstance;)L" + potionCls + ";"
        );
        registerMethod(
                "net/minecraft/world/item/Item", "getDefaultInstance",
                "()Lnet/minecraft/world/item/ItemStack;",
                Opcodes.INVOKESTATIC, wgBridge, "safeGetDefaultInstance",
                "(Lnet/minecraft/world/item/Item;)Lnet/minecraft/world/item/ItemStack;",
                false
        );
        registerConstructorFactory(
                "net/minecraft/core/particles/ItemParticleOption",
                "(Lnet/minecraft/core/particles/ParticleType;Lnet/minecraft/world/item/ItemStack;)V",
                wgBridge, "createItemParticleOption",
                "(Lnet/minecraft/core/particles/ParticleType;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/core/particles/ItemParticleOption;"
        );

        String composterCls = "net/minecraft/world/level/block/ComposterBlock";
        String compostablesDesc = "Lit/unimi/dsi/fastutil/objects/Object2FloatMap;";
        for (String compMethod : new String[]{"add", "method_17753", "m_51921_"}) {
            registerMethod(
                    composterCls, compMethod, "(FLnet/minecraft/world/level/ItemLike;)V",
                    Opcodes.INVOKESTATIC, wgBridge, "addCompostable", "(FLnet/minecraft/world/level/ItemLike;)V",
                    false
            );
        }
        for (String compField : new String[]{"COMPOSTABLES", "field_17566", "f_51914_"}) {
            registerField(
                    composterCls, compField, compostablesDesc,
                    wgBridge, "COMPOSTABLES", compostablesDesc
            );
        }

        String lrCls = "net/minecraft/client/renderer/LevelRenderer";
        String gizmoCollDesc = "()Lnet/minecraft/gizmos/Gizmos$TemporaryCollection;";
        registerMethod(
                lrCls, "collectPerFrameGizmos", gizmoCollDesc,
                Opcodes.INVOKEVIRTUAL, lrCls, "collectPerFrameRenderThreadGizmos", gizmoCollDesc, false
        );
        registerMixinMethodRename(lrCls, "collectPerFrameGizmos", "collectPerFrameRenderThreadGizmos");

        String addLayersCls = "io/github/mcbridge/shim/forge/LegacyClientEventsBridge$EntityRenderersEvent$AddLayers";
        String getEntRenDesc = "(Lnet/minecraft/world/entity/EntityType;)Lnet/minecraft/client/renderer/entity/EntityRenderer;";
        registerMethod(
                addLayersCls, "getRenderer", getEntRenDesc,
                Opcodes.INVOKEVIRTUAL, addLayersCls, "getEntityRenderer", getEntRenDesc, false
        );

        String legacyCli = "io/github/mcbridge/shim/mc/LegacyClientShims";
        String mcCls = "net/minecraft/client/Minecraft";
        String mcDesc = "L" + mcCls + ";";
        String screenDesc = "Lnet/minecraft/client/gui/screens/Screen;";
        String itemRenDesc = "L" + legacyCli + "$ItemRenderer;";
        String blockRenDesc = "L" + legacyCli + "$BlockRenderDispatcher;";
        registerMethod(
                mcCls, "setScreen", "(" + screenDesc + ")V",
                Opcodes.INVOKESTATIC, legacyCli, "setScreen", "(" + mcDesc + screenDesc + ")V", false
        );
        registerMethod(
                mcCls, "getItemRenderer", "()" + itemRenDesc,
                Opcodes.INVOKESTATIC, legacyCli, "getItemRenderer", "(" + mcDesc + ")" + itemRenDesc, false
        );
        registerMethod(
                "net/minecraft/client/renderer/entity/EntityRendererProvider$Context",
                "getItemRenderer", "()" + itemRenDesc,
                Opcodes.INVOKESTATIC, legacyCli, "getContextItemRenderer",
                "(Lnet/minecraft/client/renderer/entity/EntityRendererProvider$Context;)" + itemRenDesc, false
        );
        registerMethod(
                mcCls, "getBlockRenderer", "()" + blockRenDesc,
                Opcodes.INVOKESTATIC, legacyCli, "getBlockRenderer", "(" + mcDesc + ")" + blockRenDesc, false
        );
        registerMethod(
                mcCls, "getEntityModels", "()Lnet/minecraft/client/model/geom/EntityModelSet;",
                Opcodes.INVOKESTATIC, legacyCli, "getEntityModels",
                "(" + mcDesc + ")Lnet/minecraft/client/model/geom/EntityModelSet;", false
        );
        for (String partial : new String[]{"getFrameTime", "getPartialTick"}) {
            registerMethod(
                    mcCls, partial, "()F",
                    Opcodes.INVOKESTATIC, legacyCli, "getFrameTime", "(" + mcDesc + ")F", false
            );
        }
        registerMethod(
                mcCls, "getTimer", "()Lnet/minecraft/client/DeltaTracker;",
                Opcodes.INVOKESTATIC, legacyCli, "getTimer",
                "(" + mcDesc + ")Lnet/minecraft/client/DeltaTracker;", false
        );
        registerMethod(
                mcCls, "getProfiler", "()Lnet/minecraft/util/profiling/ProfilerFiller;",
                Opcodes.INVOKESTATIC, legacyCli, "getProfiler",
                "(" + mcDesc + ")Lnet/minecraft/util/profiling/ProfilerFiller;", false
        );
        registerMethod(
                mcCls, "renderBuffers", "()Lnet/minecraft/client/renderer/RenderBuffers;",
                Opcodes.INVOKESTATIC, legacyCli, "getRenderBuffers",
                "(" + mcDesc + ")Lnet/minecraft/client/renderer/RenderBuffers;", false
        );
        registerMethod(
                "net/minecraft/client/gui/Gui", "setOverlayMessage",
                "(Lnet/minecraft/network/chat/Component;Z)V",
                Opcodes.INVOKESTATIC, legacyCli, "setOverlayMessage",
                "(Lnet/minecraft/client/gui/Gui;Lnet/minecraft/network/chat/Component;Z)V", false
        );
        registerMethod(
                "net/minecraft/client/renderer/GameRenderer", "getGameRenderState",
                "()Lnet/minecraft/client/renderer/state/GameRenderState;",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/client/renderer/GameRenderer", "gameRenderState",
                "()Lnet/minecraft/client/renderer/state/GameRenderState;", false
        );
        registerMethod(
                "com/mojang/blaze3d/platform/InputConstants", "isKeyDown",
                "(Lcom/mojang/blaze3d/platform/Window;I)Z",
                Opcodes.INVOKESTATIC, legacyCli, "isKeyDown",
                "(Lcom/mojang/blaze3d/platform/Window;I)Z", false
        );
        registerMethod(
                "com/mojang/blaze3d/platform/InputConstants", "isKeyDown",
                "(JI)Z",
                Opcodes.INVOKESTATIC, legacyCli, "isKeyDown",
                "(JI)Z", false
        );
        registerMethod(
                "net/minecraft/world/scores/PlayerTeam", "getColor",
                "()Lnet/minecraft/ChatFormatting;",
                Opcodes.INVOKESTATIC, legacyCli, "getTeamColor",
                "(Lnet/minecraft/world/scores/PlayerTeam;)Lnet/minecraft/ChatFormatting;", false
        );
        String chunkPkt = "net/minecraft/network/protocol/game/ClientboundLevelChunkWithLightPacket";
        registerMethod(chunkPkt, "getX", "()I", Opcodes.INVOKEVIRTUAL, chunkPkt, "x", "()I", false);
        registerMethod(chunkPkt, "getZ", "()I", Opcodes.INVOKEVIRTUAL, chunkPkt, "z", "()I", false);
        registerConstructorFactory(
                "net/minecraft/client/renderer/feature/FeatureRenderDispatcher",
                "(Lnet/minecraft/client/renderer/SubmitNodeStorage;Lnet/minecraft/client/resources/model/ModelManager;"
                        + "L" + legacyCli + "$MultiBufferSource$BufferSource;"
                        + "Lnet/minecraft/client/resources/model/sprite/AtlasManager;"
                        + "L" + legacyCli + "$OutlineBufferSource;"
                        + "L" + legacyCli + "$MultiBufferSource$BufferSource;"
                        + "Lnet/minecraft/client/gui/Font;Lnet/minecraft/client/renderer/state/GameRenderState;)V",
                legacyCli, "createFeatureRenderDispatcher",
                "(Ljava/lang/Object;Lnet/minecraft/client/resources/model/ModelManager;"
                        + "Ljava/lang/Object;Lnet/minecraft/client/resources/model/sprite/AtlasManager;"
                        + "Ljava/lang/Object;Ljava/lang/Object;"
                        + "Lnet/minecraft/client/gui/Font;Lnet/minecraft/client/renderer/state/GameRenderState;)"
                        + "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;"
        );

        String renderShapeCls = "net/minecraft/world/level/block/RenderShape";
        String renderShapeDesc = "L" + renderShapeCls + ";";
        for (String rsField : new String[]{"ENTITYBLOCK_ANIMATED", "field_11456", "f_60459_"}) {
            registerField(renderShapeCls, rsField, renderShapeDesc, renderShapeCls, "INVISIBLE", renderShapeDesc);
        }

        String irCls = "net/minecraft/world/InteractionResult";
        String irDesc = "L" + irCls + ";";
        String irSuccessDesc = "L" + irCls + "$Success;";
        registerField(irCls, "SUCCESS", irDesc, irCls, "SUCCESS", irSuccessDesc);
        registerField(irCls, "SUCCESS_SERVER", irDesc, irCls, "SUCCESS_SERVER", irSuccessDesc);
        registerField(irCls, "CONSUME", irDesc, irCls, "CONSUME", irSuccessDesc);
        registerField(irCls, "FAIL", irDesc, irCls, "FAIL", "L" + irCls + "$Fail;");
        registerField(irCls, "PASS", irDesc, irCls, "PASS", "L" + irCls + "$Pass;");

        registerField(
                "com/mojang/blaze3d/vertex/DefaultVertexFormat", "EMPTY",
                "Lcom/mojang/renderpearl/api/vertex/VertexFormat;",
                "com/mojang/blaze3d/vertex/DefaultVertexFormat", "POSITION",
                "Lcom/mojang/renderpearl/api/vertex/VertexFormat;"
        );
        registerField(
                "net/minecraft/client/renderer/RenderPipelines", "FOG_SNIPPET",
                "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline$Snippet;",
                "net/minecraft/client/renderer/RenderPipelines", "MATRICES_FOG_SNIPPET",
                "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline$Snippet;"
        );
        for (String weatherName : new String[]{"WEATHER_DEPTH_WRITE", "WEATHER_NO_DEPTH_WRITE"}) {
            registerField(
                    "net/minecraft/client/renderer/RenderPipelines", weatherName,
                    "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;",
                    "net/minecraft/client/renderer/RenderPipelines", "WEATHER",
                    "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;"
            );
        }

        String erdCls = "net/minecraft/client/renderer/entity/EntityRenderDispatcher";
        String itemHandRenDesc = "L" + legacyCli + "$ItemInHandRenderer;";
        registerMethod(
                erdCls, "getItemInHandRenderer", "()" + itemHandRenDesc,
                Opcodes.INVOKESTATIC, legacyCli, "getItemInHandRenderer",
                "(L" + erdCls + ";)" + itemHandRenDesc, false
        );

        String erpCtx = "net/minecraft/client/renderer/entity/EntityRendererProvider$Context";
        registerMethod(
                erpCtx, "getModelManager", "()Lnet/minecraft/client/resources/model/ModelManager;",
                Opcodes.INVOKESTATIC, legacyCli, "getContextModelManager",
                "(L" + erpCtx + ";)Lnet/minecraft/client/resources/model/ModelManager;", false
        );
        registerConstructorFactory(
                erpCtx,
                "(L" + erdCls + ";" + itemRenDesc + blockRenDesc + itemHandRenDesc
                        + "Lnet/minecraft/server/packs/resources/ResourceManager;"
                        + "Lnet/minecraft/client/model/geom/EntityModelSet;Lnet/minecraft/client/gui/Font;)V",
                legacyCli, "createEntityRendererContext",
                "(L" + erdCls + ";" + itemRenDesc + blockRenDesc + itemHandRenDesc
                        + "Lnet/minecraft/server/packs/resources/ResourceManager;"
                        + "Lnet/minecraft/client/model/geom/EntityModelSet;Lnet/minecraft/client/gui/Font;)L" + erpCtx + ";"
        );
        registerConstructorFactory(
                "net/minecraft/client/renderer/entity/layers/BeeStingerLayer",
                "(Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;)V",
                legacyCli, "createBeeStingerLayer",
                "(Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;)Lnet/minecraft/client/renderer/entity/layers/BeeStingerLayer;"
        );
        registerConstructorFactory(
                "net/minecraft/client/renderer/entity/layers/Deadmau5EarsLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;)V",
                legacyCli, "createDeadmau5EarsLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;)Lnet/minecraft/client/renderer/entity/layers/Deadmau5EarsLayer;"
        );
        registerMethod(
                "net/minecraft/client/renderer/entity/EntityRenderers", "register",
                "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/client/renderer/entity/EntityRendererProvider;)V",
                Opcodes.INVOKESTATIC, legacyCli, "registerEntityRendererSafe",
                "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/client/renderer/entity/EntityRendererProvider;)V",
                false
        );
        registerMethod(
                "net/minecraft/client/renderer/blockentity/BlockEntityRenderers", "register",
                "(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/client/renderer/blockentity/BlockEntityRendererProvider;)V",
                Opcodes.INVOKESTATIC, legacyCli, "registerBlockEntityRendererSafe",
                "(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/client/renderer/blockentity/BlockEntityRendererProvider;)V",
                false
        );
        registerMethod(
                "net/minecraft/client/model/geom/ModelPart", "getAllParts",
                "()Ljava/util/stream/Stream;",
                Opcodes.INVOKESTATIC, legacyCli, "getModelPartAllPartsStream",
                "(Lnet/minecraft/client/model/geom/ModelPart;)Ljava/util/stream/Stream;",
                false
        );
        registerMethod(
                erpCtx, "getItemInHandRenderer", "()" + itemHandRenDesc,
                Opcodes.INVOKESTATIC, legacyCli, "getContextItemInHandRenderer",
                "(L" + erpCtx + ";)" + itemHandRenDesc,
                false
        );
        registerMethod(
                erpCtx, "getBlockRenderDispatcher", "()" + blockRenDesc,
                Opcodes.INVOKESTATIC, legacyCli, "getContextBlockRenderDispatcher",
                "(L" + erpCtx + ";)" + blockRenDesc,
                false
        );
        registerConstructorFactory(
                "net/minecraft/client/renderer/entity/layers/ItemInHandLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;" + itemHandRenDesc + ")V",
                legacyCli, "createItemInHandLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;" + itemHandRenDesc + ")Lnet/minecraft/client/renderer/entity/layers/ItemInHandLayer;"
        );
        registerConstructorFactory(
                "net/minecraft/client/renderer/entity/layers/CrossedArmsItemLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;" + itemHandRenDesc + ")V",
                legacyCli, "createCrossedArmsItemLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;" + itemHandRenDesc + ")Lnet/minecraft/client/renderer/entity/layers/CrossedArmsItemLayer;"
        );
        registerConstructorFactory(
                "net/minecraft/client/renderer/entity/layers/PlayerItemInHandLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;" + itemHandRenDesc + ")V",
                legacyCli, "createPlayerItemInHandLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;" + itemHandRenDesc + ")Lnet/minecraft/client/renderer/entity/layers/PlayerItemInHandLayer;"
        );
        registerConstructorFactory(
                "net/minecraft/client/renderer/entity/layers/CustomHeadLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;Lnet/minecraft/client/model/geom/EntityModelSet;" + itemHandRenDesc + ")V",
                legacyCli, "createCustomHeadLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;Lnet/minecraft/client/model/geom/EntityModelSet;" + itemHandRenDesc + ")Lnet/minecraft/client/renderer/entity/layers/CustomHeadLayer;"
        );
        registerConstructorFactory(
                "net/minecraft/client/renderer/entity/layers/ArrowLayer",
                "(L" + erpCtx + ";Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;)V",
                legacyCli, "createArrowLayer",
                "(L" + erpCtx + ";Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;)Lnet/minecraft/client/renderer/entity/layers/ArrowLayer;"
        );

        String mobEffCls = "net/minecraft/world/effect/MobEffects";
        String mobEffHolderDesc = "Lnet/minecraft/core/Holder;";
        String[][] mobEffAliases = {
                {"MOVEMENT_SPEED", "SPEED"},
                {"MOVEMENT_SLOWDOWN", "SLOWNESS"},
                {"DIG_SPEED", "HASTE"},
                {"DIG_SLOWDOWN", "MINING_FATIGUE"},
                {"DAMAGE_BOOST", "STRENGTH"},
                {"HEAL", "INSTANT_HEALTH"},
                {"HARM", "INSTANT_DAMAGE"},
                {"JUMP", "JUMP_BOOST"},
                {"CONFUSION", "NAUSEA"},
                {"DAMAGE_RESISTANCE", "RESISTANCE"}
        };
        for (String[] pair : mobEffAliases) {
            registerField(mobEffCls, pair[0], mobEffHolderDesc, mobEffCls, pair[1], mobEffHolderDesc);
        }

        String typedIface = "net/minecraft/core/TypedInstance";
        String typedIsDesc = "(Ljava/lang/Object;)Z";
        for (String tiOwner : new String[]{
                typedIface,
                "net/minecraft/world/level/block/state/BlockState",
                "net/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase",
                "net/minecraft/world/item/ItemStack",
                "net/minecraft/world/item/ItemInstance",
                "net/minecraft/world/level/material/FluidState",
                "net/minecraft/world/entity/Entity",
                "net/minecraft/world/entity/LivingEntity",
                "net/minecraft/world/entity/Mob",
                "net/minecraft/world/entity/player/Player"
        }) {
            registerMethod(
                    tiOwner, "is", "(Lnet/minecraft/core/Holder;)Z",
                    Opcodes.INVOKESTATIC,
                    "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge",
                    "typedInstanceIsHolder",
                    "(Lnet/minecraft/core/TypedInstance;Lnet/minecraft/core/Holder;)Z",
                    false
            );
        }
        String bsCls = "net/minecraft/world/level/block/state/BlockState";
        String bsBaseCls = "net/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase";
        String bsBaseDesc = "L" + bsBaseCls + ";";
        for (String owner : new String[]{bsCls, bsBaseCls}) {
            registerMethod(
                    owner, "is", "(Lnet/minecraft/world/level/block/Block;)Z",
                    Opcodes.INVOKEINTERFACE, typedIface, "is", typedIsDesc, true
            );
            registerMethod(
                    owner, "getOffset",
                    "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/Vec3;",
                    Opcodes.INVOKESTATIC, wgBridge, "getBlockStateOffset",
                    "(" + bsBaseDesc + "Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/Vec3;",
                    false
            );
            registerMethod(
                    owner, "getOcclusionShape",
                    "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
                    Opcodes.INVOKESTATIC, wgBridge, "getBlockStateOcclusionShape",
                    "(" + bsBaseDesc + "Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
                    false
            );
            registerMethod(
                    owner, "isSolidRender",
                    "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z",
                    Opcodes.INVOKESTATIC, wgBridge, "isBlockStateSolidRender",
                    "(" + bsBaseDesc + "Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z",
                    false
            );
            registerMethod(
                    owner, "isPathfindable",
                    "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/pathfinder/PathComputationType;)Z",
                    Opcodes.INVOKESTATIC, wgBridge, "isBlockStatePathfindable",
                    "(" + bsBaseDesc + "Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/pathfinder/PathComputationType;)Z",
                    false
            );
            registerMethod(
                    owner, "getSoundType",
                    "(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/level/block/SoundType;",
                    Opcodes.INVOKESTATIC, wgBridge, "getBlockStateSoundType",
                    "(" + bsBaseDesc + "Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/level/block/SoundType;",
                    false
            );
            registerMethod(
                    owner, "blocksMotion", "()Z",
                    Opcodes.INVOKESTATIC, wgBridge, "blocksMotion",
                    "(" + bsBaseDesc + ")Z", false
            );
            registerMethod(
                    owner, "rotate",
                    "(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Rotation;)L" + bsCls + ";",
                    Opcodes.INVOKESTATIC, wgBridge, "rotateBlockState",
                    "(" + bsBaseDesc + "Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Rotation;)L" + bsCls + ";",
                    false
            );
        }
        registerMethod(
                "net/minecraft/world/item/ItemStack", "is", "(Lnet/minecraft/world/item/Item;)Z",
                Opcodes.INVOKEINTERFACE, typedIface, "is", typedIsDesc, true
        );
        registerMethod(
                "net/minecraft/world/item/ItemInstance", "is", "(Lnet/minecraft/world/item/Item;)Z",
                Opcodes.INVOKEINTERFACE, typedIface, "is", typedIsDesc, true
        );
        registerMethod(
                "net/minecraft/world/level/material/FluidState", "is", "(Lnet/minecraft/world/level/material/Fluid;)Z",
                Opcodes.INVOKEINTERFACE, typedIface, "is", typedIsDesc, true
        );

        // v19: NeoForge Supplier<DataComponentType> extensions + FloatProviderType
        registerClass("net/minecraft/util/valueproviders/FloatProviderType", wgBridge + "$FloatProviderType");
        String stackCls = "net/minecraft/world/item/ItemStack";
        String compGetterIface = "net/minecraft/core/component/DataComponentGetter";
        String supDesc = "Ljava/util/function/Supplier;";
        for (String itemCompOwner : new String[]{stackCls, "net/minecraft/world/item/ItemInstance"}) {
            registerMethod(
                    itemCompOwner, "has", "(" + supDesc + ")Z",
                    Opcodes.INVOKESTATIC, wgBridge, "itemStackHasComponent",
                    "(L" + stackCls + ";" + supDesc + ")Z", false
            );
            registerMethod(
                    itemCompOwner, "get", "(" + supDesc + ")Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC, wgBridge, "itemStackGetComponent",
                    "(L" + stackCls + ";" + supDesc + ")Ljava/lang/Object;", false
            );
            registerMethod(
                    itemCompOwner, "set", "(" + supDesc + "Ljava/lang/Object;)Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC, wgBridge, "itemStackSetComponent",
                    "(L" + stackCls + ";" + supDesc + "Ljava/lang/Object;)Ljava/lang/Object;", false
            );
            registerMethod(
                    itemCompOwner, "remove", "(" + supDesc + ")Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC, wgBridge, "itemStackRemoveComponent",
                    "(L" + stackCls + ";" + supDesc + ")Ljava/lang/Object;", false
            );
        }
        for (String getterOwner : new String[]{
                stackCls,
                "net/minecraft/world/item/ItemInstance",
                "net/minecraft/core/component/DataComponentHolder",
                "net/minecraft/core/component/DataComponentMap",
                compGetterIface
        }) {
            registerMethod(
                    getterOwner, "getOrDefault", "(" + supDesc + "Ljava/lang/Object;)Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC, wgBridge, "dataComponentGetOrDefault",
                    "(L" + compGetterIface + ";" + supDesc + "Ljava/lang/Object;)Ljava/lang/Object;", false
            );
            registerMethod(
                    getterOwner, "get", "(" + supDesc + ")Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC, "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge", "getComponentFromGetter",
                    "(L" + compGetterIface + ";" + supDesc + ")Ljava/lang/Object;", false
            );
            registerMethod(
                    getterOwner, "has", "(" + supDesc + ")Z",
                    Opcodes.INVOKESTATIC, "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge", "hasComponentOnGetter",
                    "(L" + compGetterIface + ";" + supDesc + ")Z", false
            );
            registerMethod(
                    getterOwner, "has", "(Lnet/minecraft/core/component/DataComponentType;)Z",
                    Opcodes.INVOKESTATIC, "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge", "hasComponentOnGetter",
                    "(L" + compGetterIface + ";Lnet/minecraft/core/component/DataComponentType;)Z", false
            );
        }

        // v20: 1.21.1 Holder-typed ArmorMaterials.* fields, ArmorMaterial legacy getters,
        // and NeoForge IAttachmentHolder getData/setData/hasData/getExistingData/removeData on MC holders
        String holderDescV20 = "Lnet/minecraft/core/Holder;";
        String toolBridgeV20 = "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems";
        String amHolderCls = toolBridgeV20 + "$LegacyArmorMaterialHolders";
        String legacyAmCls = toolBridgeV20 + "$LegacyArmorMaterials";
        String vanillaAmIface = "net/minecraft/world/item/equipment/ArmorMaterials";
        for (String matField : new String[]{
                "LEATHER", "COPPER", "CHAIN", "CHAINMAIL", "IRON", "GOLD",
                "DIAMOND", "TURTLE", "TURTLE_SCUTE", "NETHERITE", "ARMADILLO", "ARMADILLO_SCUTE"
        }) {
            registerField(legacyAmCls, matField, holderDescV20, amHolderCls, matField, holderDescV20);
            registerField(vanillaAmIface, matField, holderDescV20, amHolderCls, matField, holderDescV20);
        }
        String amCls = "net/minecraft/world/item/equipment/ArmorMaterial";
        String amDescV20 = "L" + amCls + ";";
        String legacyArmorTypeDesc = "L" + toolBridgeV20 + "$LegacyArmorItem$Type;";
        registerMethod(
                amCls, "getDefense", "(" + legacyArmorTypeDesc + ")I",
                Opcodes.INVOKESTATIC, toolBridgeV20, "getArmorMaterialDefense",
                "(" + amDescV20 + legacyArmorTypeDesc + ")I", false
        );
        registerMethod(
                amCls, "repairIngredient", "()Ljava/util/function/Supplier;",
                Opcodes.INVOKESTATIC, toolBridgeV20, "getArmorMaterialRepairIngredient",
                "(" + amDescV20 + ")Ljava/util/function/Supplier;", false
        );
        registerMethod(
                amCls, "layers", "()Ljava/util/List;",
                Opcodes.INVOKESTATIC, toolBridgeV20, "getArmorMaterialLayers",
                "(" + amDescV20 + ")Ljava/util/List;", false
        );
        // v21: stripped ConfigurableArmorMaterial duck cast from guarded-skipped mowziesmobs ArmorMaterialMixin
        registerMethod(
                "com/bobmowzie/mowziesmobs/server/config/ConfigurableArmorMaterial",
                "mowziesmobs$setConfig",
                "(Lcom/bobmowzie/mowziesmobs/server/config/ConfigHandler$ArmorConfig;)V",
                Opcodes.INVOKESTATIC,
                toolBridgeV20,
                "storeConfigurableArmorMaterialConfig",
                "(Ljava/lang/Object;Ljava/lang/Object;)V",
                false
        );

        String capBridgeV20 = "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge";
        String attachTypeDesc = "L" + capBridgeV20 + "$AttachmentType;";
        for (String attachOwner : new String[]{
                "net/minecraft/world/entity/Entity",
                "net/minecraft/world/entity/LivingEntity",
                "net/minecraft/world/entity/Mob",
                "net/minecraft/world/entity/PathfinderMob",
                "net/minecraft/world/entity/Marker",
                "net/minecraft/world/entity/AgeableMob",
                "net/minecraft/world/entity/animal/Animal",
                "net/minecraft/world/entity/TamableAnimal",
                "net/minecraft/world/entity/monster/Monster",
                "net/minecraft/world/entity/npc/villager/Villager",
                "net/minecraft/world/entity/npc/villager/AbstractVillager",
                "net/minecraft/world/entity/raid/Raider",
                "net/minecraft/world/entity/item/ItemEntity",
                "net/minecraft/world/entity/player/Player",
                "net/minecraft/server/level/ServerPlayer",
                "net/minecraft/client/player/LocalPlayer",
                "net/minecraft/client/player/AbstractClientPlayer",
                "net/minecraft/world/level/block/entity/BlockEntity",
                "net/minecraft/world/level/Level",
                "net/minecraft/server/level/ServerLevel",
                "net/minecraft/client/multiplayer/ClientLevel",
                "net/minecraft/world/level/chunk/LevelChunk",
                "net/minecraft/world/level/chunk/ChunkAccess"
        }) {
            for (String typeParam : new String[]{supDesc, attachTypeDesc}) {
                registerMethod(
                        attachOwner, "hasData", "(" + typeParam + ")Z",
                        Opcodes.INVOKESTATIC, capBridgeV20, "hasAttachmentData",
                        "(Ljava/lang/Object;Ljava/lang/Object;)Z", false
                );
                registerMethod(
                        attachOwner, "getData", "(" + typeParam + ")Ljava/lang/Object;",
                        Opcodes.INVOKESTATIC, capBridgeV20, "getAttachmentData",
                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false
                );
                registerMethod(
                        attachOwner, "getExistingData", "(" + typeParam + ")Ljava/util/Optional;",
                        Opcodes.INVOKESTATIC, capBridgeV20, "getExistingAttachmentData",
                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/Optional;", false
                );
                registerMethod(
                        attachOwner, "getExistingDataOrNull", "(" + typeParam + ")Ljava/lang/Object;",
                        Opcodes.INVOKESTATIC, capBridgeV20, "getExistingAttachmentDataOrNull",
                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false
                );
                registerMethod(
                        attachOwner, "setData", "(" + typeParam + "Ljava/lang/Object;)Ljava/lang/Object;",
                        Opcodes.INVOKESTATIC, capBridgeV20, "setAttachmentData",
                        "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false
                );
                registerMethod(
                        attachOwner, "removeData", "(" + typeParam + ")Ljava/lang/Object;",
                        Opcodes.INVOKESTATIC, capBridgeV20, "removeAttachmentData",
                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false
                );
                registerMethod(
                        attachOwner, "syncData", "(" + typeParam + ")V",
                        Opcodes.INVOKESTATIC, capBridgeV20, "syncAttachmentData",
                        "(Ljava/lang/Object;Ljava/lang/Object;)V", false
                );
            }
        }

        // v22: ModelPart.copyFrom(ModelPart) removed in MC 26.3 (replaced by loadPose(other.storePose()))
        registerMethod(
                "net/minecraft/client/model/geom/ModelPart",
                "copyFrom",
                "(Lnet/minecraft/client/model/geom/ModelPart;)V",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/mc/LegacyClientShims",
                "copyModelPartPose",
                "(Lnet/minecraft/client/model/geom/ModelPart;Lnet/minecraft/client/model/geom/ModelPart;)V",
                false
        );

        // v25: Advancement EntityPredicate.ADVANCEMENT_CODEC, LootItemConditionalFunction, LootContext,
        //      ShapedRecipe/RecipeManager/Ingredient, EntityDataSerializers, and Entity AI goal redirects
        String wgV25 = "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge";
        String vtV25 = "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge";
        registerField(
                "net/minecraft/advancements/predicates/entity/EntityPredicate",
                "ADVANCEMENT_CODEC", "Lcom/mojang/serialization/Codec;",
                vtV25 + "$ContextAwarePredicate",
                "ADVANCEMENT_CODEC", "Lcom/mojang/serialization/Codec;"
        );
        registerField(
                "net/minecraft/core/Holder",
                "ANY", "Lnet/minecraft/core/Holder;",
                vtV25 + "$ContextAwarePredicate",
                "ANY", "Lnet/minecraft/core/Holder;"
        );
        registerField(
                "net/minecraft/core/Holder",
                "CODEC", "Lcom/mojang/serialization/Codec;",
                vtV25 + "$ContextAwarePredicate",
                "CODEC", "Lcom/mojang/serialization/Codec;"
        );
        registerMethod(
                "net/minecraft/core/Holder",
                "matches", "(Lnet/minecraft/world/level/storage/loot/LootContext;)Z",
                Opcodes.INVOKESTATIC,
                vtV25 + "$ContextAwarePredicate",
                "matches", "(Lnet/minecraft/core/Holder;Lnet/minecraft/world/level/storage/loot/LootContext;)Z",
                false
        );
        registerMethod(
                "net/minecraft/core/Holder",
                "create", "([Lnet/minecraft/world/level/storage/loot/predicates/LootItemCondition;)Lnet/minecraft/core/Holder;",
                Opcodes.INVOKESTATIC,
                vtV25 + "$ContextAwarePredicate",
                "create", "([Lnet/minecraft/world/level/storage/loot/predicates/LootItemCondition;)Lnet/minecraft/core/Holder;",
                false
        );
        registerMethod(
                "net/minecraft/core/Holder",
                "validate", "(Lnet/minecraft/world/level/storage/loot/ValidationContext;)V",
                Opcodes.INVOKESTATIC,
                vtV25 + "$ContextAwarePredicate",
                "validate", "(Lnet/minecraft/core/Holder;Lnet/minecraft/world/level/storage/loot/ValidationContext;)V",
                false
        );
        registerField(
                "net/minecraft/network/syncher/EntityDataSerializers",
                "OPTIONAL_UUID", "Lnet/minecraft/network/syncher/EntityDataSerializer;",
                vtV25 + "$LegacyEntityDataSerializers",
                "OPTIONAL_UUID", "Lnet/minecraft/network/syncher/EntityDataSerializer;"
        );
        registerField(
                "net/minecraft/network/syncher/EntityDataSerializers",
                "COMPOUND_TAG", "Lnet/minecraft/network/syncher/EntityDataSerializer;",
                vtV25 + "$LegacyEntityDataSerializers",
                "COMPOUND_TAG", "Lnet/minecraft/network/syncher/EntityDataSerializer;"
        );
        registerField(
                "net/minecraft/world/item/crafting/Ingredient",
                "EMPTY", "Lnet/minecraft/world/item/crafting/Ingredient;",
                wgV25,
                "EMPTY_INGREDIENT", "Lnet/minecraft/world/item/crafting/Ingredient;"
        );

        registerMethod(
                "net/minecraft/world/level/storage/loot/functions/LootItemConditionalFunction",
                "commonFields",
                "(Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;)Lcom/mojang/datafixers/Products$P1;",
                Opcodes.INVOKESTATIC,
                wgV25 + "$LegacyLootItemConditionalFunction",
                "legacyCommonFields",
                "(Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;)Lcom/mojang/datafixers/Products$P1;",
                false
        );
        String ctxKeyDesc = "Lnet/minecraft/util/context/ContextKey;";
        String lootCtxCls = "net/minecraft/world/level/storage/loot/LootContext";
        registerMethod(
                lootCtxCls, "getOptionalParameter", "(" + ctxKeyDesc + ")Ljava/lang/Object;",
                Opcodes.INVOKEVIRTUAL, lootCtxCls, "getOptional", "(" + ctxKeyDesc + ")Ljava/lang/Object;", false
        );
        registerMethod(
                lootCtxCls, "getParamOrNull", "(" + ctxKeyDesc + ")Ljava/lang/Object;",
                Opcodes.INVOKEVIRTUAL, lootCtxCls, "getOptional", "(" + ctxKeyDesc + ")Ljava/lang/Object;", false
        );
        registerMethod(
                lootCtxCls, "getParameter", "(" + ctxKeyDesc + ")Ljava/lang/Object;",
                Opcodes.INVOKESTATIC, wgV25, "getLootContextParam",
                "(L" + lootCtxCls + ";" + ctxKeyDesc + ")Ljava/lang/Object;", false
        );
        registerMethod(
                lootCtxCls, "getParam", "(" + ctxKeyDesc + ")Ljava/lang/Object;",
                Opcodes.INVOKESTATIC, wgV25, "getLootContextParam",
                "(L" + lootCtxCls + ";" + ctxKeyDesc + ")Ljava/lang/Object;", false
        );
        registerMethod(
                lootCtxCls, "hasParam", "(" + ctxKeyDesc + ")Z",
                Opcodes.INVOKEVIRTUAL, lootCtxCls, "hasParameter", "(" + ctxKeyDesc + ")Z", false
        );

        String shapedCls = "net/minecraft/world/item/crafting/ShapedRecipe";
        registerMethod(
                shapedCls, "getCommonInfo", "()Lnet/minecraft/world/item/crafting/Recipe$CommonInfo;",
                Opcodes.INVOKESTATIC, wgV25, "getShapedRecipeCommonInfo",
                "(L" + shapedCls + ";)Lnet/minecraft/world/item/crafting/Recipe$CommonInfo;", false
        );
        registerMethod(
                shapedCls, "getBookInfo", "()Lnet/minecraft/world/item/crafting/CraftingRecipe$CraftingBookInfo;",
                Opcodes.INVOKESTATIC, wgV25, "getShapedRecipeBookInfo",
                "(L" + shapedCls + ";)Lnet/minecraft/world/item/crafting/CraftingRecipe$CraftingBookInfo;", false
        );
        registerMethod(
                shapedCls, "getPattern", "()Lnet/minecraft/world/item/crafting/ShapedRecipePattern;",
                Opcodes.INVOKESTATIC, wgV25, "getShapedRecipePattern",
                "(L" + shapedCls + ";)Lnet/minecraft/world/item/crafting/ShapedRecipePattern;", false
        );
        registerMethod(
                shapedCls, "getResult", "()Lnet/minecraft/world/item/ItemStackTemplate;",
                Opcodes.INVOKESTATIC, wgV25, "getShapedRecipeResult",
                "(L" + shapedCls + ";)Lnet/minecraft/world/item/ItemStackTemplate;", false
        );
        registerMethod(
                shapedCls, "itemStackFromJson", "(Lcom/google/gson/JsonObject;)Lnet/minecraft/world/item/ItemStack;",
                Opcodes.INVOKESTATIC, wgV25, "shapedRecipeItemStackFromJson",
                "(Lcom/google/gson/JsonObject;)Lnet/minecraft/world/item/ItemStack;", false
        );
        registerMethod(
                shapedCls, "itemFromJson", "(Lcom/google/gson/JsonObject;)Lnet/minecraft/world/item/Item;",
                Opcodes.INVOKESTATIC, wgV25, "shapedRecipeItemFromJson",
                "(Lcom/google/gson/JsonObject;)Lnet/minecraft/world/item/Item;", false
        );
        registerMethod(
                "net/minecraft/world/item/crafting/Ingredient", "fromJson",
                "(Lcom/google/gson/JsonElement;)Lnet/minecraft/world/item/crafting/Ingredient;",
                Opcodes.INVOKESTATIC, wgV25, "ingredientFromJson",
                "(Lcom/google/gson/JsonElement;)Lnet/minecraft/world/item/crafting/Ingredient;", false
        );
        registerMethod(
                "net/minecraft/world/item/crafting/Ingredient", "fromJson",
                "(Lcom/google/gson/JsonElement;Z)Lnet/minecraft/world/item/crafting/Ingredient;",
                Opcodes.INVOKESTATIC, wgV25, "ingredientFromJson",
                "(Lcom/google/gson/JsonElement;Z)Lnet/minecraft/world/item/crafting/Ingredient;", false
        );
        registerMethod(
                "net/minecraft/world/item/crafting/RecipeManager", "recipeMap",
                "()Lnet/minecraft/world/item/crafting/RecipeMap;",
                Opcodes.INVOKESTATIC, wgV25, "getRecipeManagerMap",
                "(Lnet/minecraft/world/item/crafting/RecipeManager;)Lnet/minecraft/world/item/crafting/RecipeMap;", false
        );
        registerMethod(
                "net/minecraft/world/item/crafting/RecipeHolder", "id",
                "()Lnet/minecraft/resources/Identifier;",
                Opcodes.INVOKESTATIC, wgV25, "getRecipeHolderId",
                "(Lnet/minecraft/world/item/crafting/RecipeHolder;)Lnet/minecraft/resources/Identifier;", false
        );
        registerMethod(
                "net/minecraft/world/item/crafting/Ingredient", "of",
                "(Lnet/minecraft/tags/TagKey;)Lnet/minecraft/world/item/crafting/Ingredient;",
                Opcodes.INVOKESTATIC, wgV25, "ingredientOfTag",
                "(Lnet/minecraft/tags/TagKey;)Lnet/minecraft/world/item/crafting/Ingredient;", false
        );
        registerMethod(
                "net/minecraft/world/item/crafting/Ingredient", "isSimple", "()Z",
                Opcodes.INVOKESTATIC, wgV25, "isIngredientSimple",
                "(Lnet/minecraft/world/item/crafting/Ingredient;)Z", false
        );
        registerMethod(
                "net/minecraft/world/item/crafting/Ingredient", "isCustom", "()Z",
                Opcodes.INVOKESTATIC, wgV25, "isIngredientCustom",
                "(Lnet/minecraft/world/item/crafting/Ingredient;)Z", false
        );
        registerMethod(
                "net/minecraft/world/item/crafting/Ingredient", "getValues", "()Lnet/minecraft/core/HolderSet;",
                Opcodes.INVOKESTATIC, wgV25, "getIngredientValues",
                "(Lnet/minecraft/world/item/crafting/Ingredient;)Lnet/minecraft/core/HolderSet;", false
        );
        registerMethod(
                "net/minecraft/world/item/crafting/Ingredient", "getItems", "()[Lnet/minecraft/world/item/ItemStack;",
                Opcodes.INVOKESTATIC, wgV25, "getIngredientItems",
                "(Lnet/minecraft/world/item/crafting/Ingredient;)[Lnet/minecraft/world/item/ItemStack;", false
        );
        registerMethod(
                "net/minecraft/world/item/crafting/Ingredient", "fromValues",
                "(Ljava/util/stream/Stream;)Lnet/minecraft/world/item/crafting/Ingredient;",
                Opcodes.INVOKESTATIC, wgV25, "ingredientFromValues",
                "(Ljava/util/stream/Stream;)Lnet/minecraft/world/item/crafting/Ingredient;", false
        );
        registerField(
                "net/minecraft/world/level/storage/loot/parameters/LootContextParams",
                "KILLER_ENTITY", "Lnet/minecraft/util/context/ContextKey;",
                "net/minecraft/world/level/storage/loot/parameters/LootContextParams",
                "ATTACKING_ENTITY", "Lnet/minecraft/util/context/ContextKey;"
        );
        registerMethod(
                "net/minecraft/world/entity/EntityType", "is",
                "(Lnet/minecraft/tags/TagKey;)Z",
                Opcodes.INVOKESTATIC, wgV25, "isEntityTypeInTag",
                "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/tags/TagKey;)Z", false
        );
        registerMethod(
                "net/minecraft/world/entity/ai/targeting/TargetingConditions", "selector",
                "(Ljava/util/function/Predicate;)Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;",
                Opcodes.INVOKESTATIC, wgV25, "targetingConditionsSelector",
                "(Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Ljava/util/function/Predicate;)Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;",
                false
        );
        registerConstructorFactory(
                "net/minecraft/world/entity/ai/goal/TemptGoal",
                "(Lnet/minecraft/world/entity/PathfinderMob;DLnet/minecraft/world/item/crafting/Ingredient;Z)V",
                wgV25, "createTemptGoal",
                "(Lnet/minecraft/world/entity/PathfinderMob;DLnet/minecraft/world/item/crafting/Ingredient;Z)Lnet/minecraft/world/entity/ai/goal/TemptGoal;"
        );
        registerConstructorFactory(
                "net/minecraft/world/entity/ai/goal/target/NearestAttackableTargetGoal",
                "(Lnet/minecraft/world/entity/Mob;Ljava/lang/Class;IZZLjava/util/function/Predicate;)V",
                wgV25, "createNearestAttackableTargetGoal",
                "(Lnet/minecraft/world/entity/Mob;Ljava/lang/Class;IZZLjava/util/function/Predicate;)Lnet/minecraft/world/entity/ai/goal/target/NearestAttackableTargetGoal;"
        );
        registerConstructorFactory(
                "net/minecraft/world/entity/ai/goal/target/NearestAttackableTargetGoal",
                "(Lnet/minecraft/world/entity/Mob;Ljava/lang/Class;ZLjava/util/function/Predicate;)V",
                wgV25, "createNearestAttackableTargetGoal",
                "(Lnet/minecraft/world/entity/Mob;Ljava/lang/Class;ZLjava/util/function/Predicate;)Lnet/minecraft/world/entity/ai/goal/target/NearestAttackableTargetGoal;"
        );

        // v31: ChunkPos/ColumnPos/EntityDimensions, RandomState, BiomeSource, StructureManager,
        //      Structure$GenerationContext, ChunkAccess, LevelHeightAccessor, Level, MaterialRules
        String wg = "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge";
        registerConstructorFactory(
                "net/minecraft/world/level/ChunkPos",
                "(Lnet/minecraft/core/BlockPos;)V",
                "net/minecraft/world/level/ChunkPos",
                "containing",
                "(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/ChunkPos;"
        );
        registerConstructorFactory(
                "net/minecraft/world/level/ChunkPos",
                "(J)V",
                "net/minecraft/world/level/ChunkPos",
                "unpack",
                "(J)Lnet/minecraft/world/level/ChunkPos;"
        );
        registerMethod(
                "net/minecraft/world/level/ChunkPos", "asLong", "(II)J",
                Opcodes.INVOKESTATIC, "net/minecraft/world/level/ChunkPos", "pack", "(II)J", false
        );
        registerMethod(
                "net/minecraft/world/level/ChunkPos", "asLong", "(Lnet/minecraft/core/BlockPos;)J",
                Opcodes.INVOKESTATIC, "net/minecraft/world/level/ChunkPos", "pack", "(Lnet/minecraft/core/BlockPos;)J", false
        );
        registerMethod(
                "net/minecraft/world/level/ChunkPos", "toLong", "()J",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/ChunkPos", "pack", "()J", false
        );

        registerMethod(
                "net/minecraft/world/level/levelgen/RandomState",
                "sampler",
                "()Lnet/minecraft/world/level/biome/Climate$Sampler;",
                Opcodes.INVOKESTATIC, wg, "getRandomStateSampler",
                "(Lnet/minecraft/world/level/levelgen/RandomState;)Lnet/minecraft/world/level/biome/Climate$Sampler;", false
        );
        registerMethod(
                "net/minecraft/world/level/levelgen/RandomState",
                "oreRandom",
                "()Lnet/minecraft/world/level/levelgen/PositionalRandomFactory;",
                Opcodes.INVOKESTATIC, wg, "getRandomStateOreRandom",
                "(Lnet/minecraft/world/level/levelgen/RandomState;)Lnet/minecraft/world/level/levelgen/PositionalRandomFactory;", false
        );

        registerMethod(
                "net/minecraft/world/level/biome/BiomeSource",
                "getNoiseBiome",
                "(IIILnet/minecraft/world/level/biome/Climate$Sampler;)Lnet/minecraft/core/Holder;",
                Opcodes.INVOKESTATIC, wg, "getNoiseBiome",
                "(Lnet/minecraft/world/level/biome/BiomeSource;IIILnet/minecraft/world/level/biome/Climate$Sampler;)Lnet/minecraft/core/Holder;", false
        );

        registerMethod(
                "net/minecraft/world/level/StructureManager",
                "startsForStructure",
                "(Lnet/minecraft/world/level/ChunkPos;Ljava/util/function/Predicate;)Ljava/util/List;",
                Opcodes.INVOKESTATIC, wg, "startsForStructure",
                "(Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/world/level/ChunkPos;Ljava/util/function/Predicate;)Ljava/util/List;", false
        );
        registerMethod(
                "net/minecraft/world/level/StructureManager",
                "startsForStructure",
                "(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/levelgen/structure/Structure;)Ljava/util/List;",
                Opcodes.INVOKESTATIC, wg, "startsForStructure",
                "(Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/levelgen/structure/Structure;)Ljava/util/List;", false
        );
        registerMethod(
                "net/minecraft/world/level/StructureManager",
                "startsForStructure",
                "(Lnet/minecraft/core/SectionPos;Lnet/minecraft/world/level/levelgen/structure/Structure;)Ljava/util/List;",
                Opcodes.INVOKESTATIC, wg, "startsForStructure",
                "(Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/core/SectionPos;Lnet/minecraft/world/level/levelgen/structure/Structure;)Ljava/util/List;", false
        );

        registerConstructorFactory(
                "net/minecraft/world/level/levelgen/structure/Structure$GenerationContext",
                "(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/world/level/biome/BiomeSource;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;JLnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/LevelHeightAccessor;Ljava/util/function/Predicate;)V",
                wg, "createStructureGenerationContext",
                "(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/world/level/biome/BiomeSource;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;JLnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/LevelHeightAccessor;Ljava/util/function/Predicate;)Lnet/minecraft/world/level/levelgen/structure/Structure$GenerationContext;"
        );
        registerConstructorFactory(
                "net/minecraft/world/level/levelgen/structure/Structure$GenerationContext",
                "(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/world/level/biome/BiomeSource;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;Lnet/minecraft/world/level/levelgen/WorldgenRandom;JLnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/LevelHeightAccessor;Ljava/util/function/Predicate;)V",
                wg, "createStructureGenerationContext",
                "(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/world/level/biome/BiomeSource;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;Lnet/minecraft/world/level/levelgen/WorldgenRandom;JLnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/LevelHeightAccessor;Ljava/util/function/Predicate;)Lnet/minecraft/world/level/levelgen/structure/Structure$GenerationContext;"
        );

        for (String chunkOwner : new String[]{
                "net/minecraft/world/level/chunk/ChunkAccess",
                "net/minecraft/world/level/chunk/LevelChunk",
                "net/minecraft/world/level/chunk/ProtoChunk",
                "net/minecraft/world/level/chunk/ImposterProtoChunk"
        }) {
            registerMethod(
                    chunkOwner, "markPosForPostprocessing", "(Lnet/minecraft/core/BlockPos;)V",
                    Opcodes.INVOKEVIRTUAL, chunkOwner, "markPosForPostProcessing", "(Lnet/minecraft/core/BlockPos;)V", false
            );
            registerMethod(
                    chunkOwner, "setBlockState",
                    "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
                    Opcodes.INVOKESTATIC, wg, "setChunkBlockState",
                    "(Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;", false
            );
        }

        for (String heightOwner : new String[]{
                "net/minecraft/world/level/LevelHeightAccessor",
                "net/minecraft/world/level/BlockGetter",
                "net/minecraft/world/level/EmptyBlockGetter",
                "net/minecraft/world/level/Level",
                "net/minecraft/server/level/ServerLevel",
                "net/minecraft/client/multiplayer/ClientLevel",
                "net/minecraft/world/level/LevelReader",
                "net/minecraft/world/level/LevelAccessor",
                "net/minecraft/world/level/ServerLevelAccessor",
                "net/minecraft/world/level/WorldGenLevel",
                "net/minecraft/server/level/WorldGenRegion",
                "net/minecraft/world/level/chunk/ChunkAccess",
                "net/minecraft/world/level/chunk/LevelChunk",
                "net/minecraft/world/level/chunk/ProtoChunk"
        }) {
            registerMethod(
                    heightOwner, "getMinBuildHeight", "()I",
                    Opcodes.INVOKESTATIC, wg, "getMinBuildHeight",
                    "(Lnet/minecraft/world/level/LevelHeightAccessor;)I", false
            );
            registerMethod(
                    heightOwner, "getMaxBuildHeight", "()I",
                    Opcodes.INVOKESTATIC, wg, "getMaxBuildHeight",
                    "(Lnet/minecraft/world/level/LevelHeightAccessor;)I", false
            );
        }

        for (String levelOwner : new String[]{
                "net/minecraft/world/level/Level",
                "net/minecraft/server/level/ServerLevel"
        }) {
            registerMethod(
                    levelOwner, "playSound",
                    "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V",
                    Opcodes.INVOKEVIRTUAL, levelOwner, "playSound",
                    "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V", false
            );
            registerMethod(
                    levelOwner, "playSound",
                    "(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V",
                    Opcodes.INVOKEVIRTUAL, levelOwner, "playSound",
                    "(Lnet/minecraft/world/entity/Entity;DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V", false
            );
            registerMethod(
                    levelOwner, "playSound",
                    "(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;)V",
                    Opcodes.INVOKEVIRTUAL, levelOwner, "playSound",
                    "(Lnet/minecraft/world/entity/Entity;DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;)V", false
            );
            registerMethod(
                    levelOwner, "playSound",
                    "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V",
                    Opcodes.INVOKEVIRTUAL, levelOwner, "playSound",
                    "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V", false
            );
            registerMethod(
                    levelOwner, "playSound",
                    "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;)V",
                    Opcodes.INVOKEINTERFACE, "net/minecraft/world/level/LevelAccessor", "playSound",
                    "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;)V", true
            );
            registerMethod(
                    levelOwner, "levelEvent",
                    "(Lnet/minecraft/world/entity/player/Player;ILnet/minecraft/core/BlockPos;I)V",
                    Opcodes.INVOKEVIRTUAL, levelOwner, "levelEvent",
                    "(Lnet/minecraft/world/entity/Entity;ILnet/minecraft/core/BlockPos;I)V", false
            );
        }

        for (String accessorOwner : new String[]{
                "net/minecraft/world/level/LevelAccessor",
                "net/minecraft/world/level/ServerLevelAccessor",
                "net/minecraft/world/level/WorldGenLevel"
        }) {
            registerMethod(
                    accessorOwner, "playSound",
                    "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V",
                    Opcodes.INVOKEINTERFACE, accessorOwner, "playSound",
                    "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V", true
            );
            registerMethod(
                    accessorOwner, "playSound",
                    "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;)V",
                    Opcodes.INVOKEINTERFACE, accessorOwner, "playSound",
                    "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;)V", true
            );
            registerMethod(
                    accessorOwner, "levelEvent",
                    "(Lnet/minecraft/world/entity/player/Player;ILnet/minecraft/core/BlockPos;I)V",
                    Opcodes.INVOKEINTERFACE, accessorOwner, "levelEvent",
                    "(Lnet/minecraft/world/entity/Entity;ILnet/minecraft/core/BlockPos;I)V", true
            );
        }

        registerMethod(
                "net/minecraft/world/level/Level", "getGameRules",
                "()Lnet/minecraft/world/level/gamerules/GameRules;",
                Opcodes.INVOKESTATIC, wg, "getLevelGameRules",
                "(Lnet/minecraft/world/level/Level;)Lnet/minecraft/world/level/gamerules/GameRules;", false
        );
        registerMethod(
                "net/minecraft/world/level/Level", "getCurrentDifficultyAt",
                "(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/DifficultyInstance;",
                Opcodes.INVOKESTATIC, wg, "getLevelCurrentDifficultyAt",
                "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/DifficultyInstance;", false
        );
        registerMethod(
                "net/minecraft/world/level/Level", "explode",
                "(Lnet/minecraft/world/entity/Entity;DDDFLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;",
                Opcodes.INVOKESTATIC, wg, "explodeLevel",
                "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;DDDFLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;", false
        );
        registerMethod(
                "net/minecraft/world/level/Level", "explode",
                "(Lnet/minecraft/world/entity/Entity;DDDFZLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;",
                Opcodes.INVOKESTATIC, wg, "explodeLevel",
                "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;DDDFZLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;", false
        );

        String mr = "net/minecraft/world/level/levelgen/material/MaterialRules";
        String mc = "Lnet/minecraft/world/level/levelgen/material/condition/MaterialCondition;";
        registerField(mr, "ON_FLOOR", mc, wg, "MATERIAL_ON_FLOOR", mc);
        registerField(mr, "UNDER_FLOOR", mc, wg, "MATERIAL_UNDER_FLOOR", mc);
        registerField(mr, "DEEP_UNDER_FLOOR", mc, wg, "MATERIAL_DEEP_UNDER_FLOOR", mc);
        registerField(mr, "VERY_DEEP_UNDER_FLOOR", mc, wg, "MATERIAL_VERY_DEEP_UNDER_FLOOR", mc);
        registerField(mr, "ON_CEILING", mc, wg, "MATERIAL_ON_CEILING", mc);
        registerField(mr, "UNDER_CEILING", mc, wg, "MATERIAL_UNDER_CEILING", mc);

        // v32: Redirect calls to skipped @Accessor/@Invoker mixins (paired with CHECKCAST stripping)
        registerMethod(
                "net/miauczel/legendary_monsters/mixin/StructureProcessorAccessor",
                "callGetType",
                "()Lio/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$StructureProcessorType;",
                Opcodes.INVOKESTATIC, wg, "getStructureProcessorType",
                "(Ljava/lang/Object;)Lio/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$StructureProcessorType;",
                false
        );
        registerMethod(
                "de/teamlapen/werewolves/mixin/MobEffectInstanceAccessor",
                "getHiddenEffect",
                "()Lnet/minecraft/world/effect/MobEffectInstance;",
                Opcodes.INVOKESTATIC, wg, "getHiddenMobEffect",
                "(Ljava/lang/Object;)Lnet/minecraft/world/effect/MobEffectInstance;",
                false
        );
        registerMethod(
                "de/teamlapen/werewolves/mixin/MobEffectInstanceAccessor",
                "invokeTickDownDuration",
                "()I",
                Opcodes.INVOKESTATIC, wg, "tickDownMobEffectDuration",
                "(Ljava/lang/Object;)I",
                false
        );
        registerMethod(
                "de/teamlapen/werewolves/mixin/TargetingConditionsAccessor",
                "getSelector",
                "()Ljava/util/function/Predicate;",
                Opcodes.INVOKESTATIC, wg, "getTargetingConditionsSelector",
                "(Ljava/lang/Object;)Ljava/util/function/Predicate;",
                false
        );
        String cs = "io/github/mcbridge/shim/mc/LegacyClientShims";
        registerMethod(
                "net/miauczel/legendary_monsters/mixin/CameraInvoker",
                "lm$setPosition", "(DDD)V",
                Opcodes.INVOKESTATIC, cs, "cameraSetPosition", "(Ljava/lang/Object;DDD)V", false
        );
        registerMethod(
                "net/miauczel/legendary_monsters/mixin/CameraInvoker",
                "lm$setRotation", "(FFF)V",
                Opcodes.INVOKESTATIC, cs, "cameraSetRotation", "(Ljava/lang/Object;FFF)V", false
        );
        registerMethod(
                "net/miauczel/legendary_monsters/mixin/CameraInvoker",
                "lm$move", "(FFF)V",
                Opcodes.INVOKESTATIC, cs, "cameraMove", "(Ljava/lang/Object;FFF)V", false
        );
        registerMethod(
                "net/miauczel/legendary_monsters/mixin/CameraInvoker",
                "lm$getMaxZoom", "(F)F",
                Opcodes.INVOKESTATIC, cs, "cameraGetMaxZoom", "(Ljava/lang/Object;F)F", false
        );

        // v34: Gui -> Gui.hud, BossHealthOverlay.getEvents, TooltipFlag & KeyMapping redirects
        String guiCls = "net/minecraft/client/gui/Gui";
        String guiDesc = "L" + guiCls + ";";
        String guiCompDesc = "Lnet/minecraft/network/chat/Component;";
        registerMethod(guiCls, "getBossOverlay", "()Lnet/minecraft/client/gui/components/BossHealthOverlay;",
                Opcodes.INVOKESTATIC, cs, "getBossOverlay",
                "(" + guiDesc + ")Lnet/minecraft/client/gui/components/BossHealthOverlay;", false);
        registerMethod(guiCls, "getGuiTicks", "()I",
                Opcodes.INVOKESTATIC, cs, "getGuiTicks", "(" + guiDesc + ")I", false);
        registerMethod(guiCls, "setNowPlaying", "(" + guiCompDesc + ")V",
                Opcodes.INVOKESTATIC, cs, "setNowPlaying", "(" + guiDesc + guiCompDesc + ")V", false);
        registerMethod(guiCls, "getDebugOverlay", "()Lnet/minecraft/client/gui/components/DebugScreenOverlay;",
                Opcodes.INVOKESTATIC, cs, "getDebugOverlay",
                "(" + guiDesc + ")Lnet/minecraft/client/gui/components/DebugScreenOverlay;", false);
        registerMethod(guiCls, "getChat", "()Lnet/minecraft/client/gui/components/ChatComponent;",
                Opcodes.INVOKESTATIC, cs, "getChat",
                "(" + guiDesc + ")Lnet/minecraft/client/gui/components/ChatComponent;", false);
        registerMethod(guiCls, "getFont", "()Lnet/minecraft/client/gui/Font;",
                Opcodes.INVOKESTATIC, cs, "getGuiFont",
                "(" + guiDesc + ")Lnet/minecraft/client/gui/Font;", false);
        registerMethod(guiCls, "getSpectatorGui", "()Lnet/minecraft/client/gui/components/spectator/SpectatorGui;",
                Opcodes.INVOKESTATIC, cs, "getSpectatorGui",
                "(" + guiDesc + ")Lnet/minecraft/client/gui/components/spectator/SpectatorGui;", false);
        registerMethod(guiCls, "getTabList", "()Lnet/minecraft/client/gui/components/PlayerTabOverlay;",
                Opcodes.INVOKESTATIC, cs, "getTabList",
                "(" + guiDesc + ")Lnet/minecraft/client/gui/components/PlayerTabOverlay;", false);
        registerMethod(guiCls, "setTitle", "(" + guiCompDesc + ")V",
                Opcodes.INVOKESTATIC, cs, "setTitle", "(" + guiDesc + guiCompDesc + ")V", false);
        registerMethod(guiCls, "setSubtitle", "(" + guiCompDesc + ")V",
                Opcodes.INVOKESTATIC, cs, "setSubtitle", "(" + guiDesc + guiCompDesc + ")V", false);
        registerMethod(guiCls, "setTimes", "(III)V",
                Opcodes.INVOKESTATIC, cs, "setTimes", "(" + guiDesc + "III)V", false);
        registerMethod(guiCls, "clearTitles", "()V",
                Opcodes.INVOKESTATIC, cs, "clearTitles", "(" + guiDesc + ")V", false);
        registerMethod(guiCls, "resetTitleTimes", "()V",
                Opcodes.INVOKESTATIC, cs, "resetTitleTimes", "(" + guiDesc + ")V", false);
        registerMethod(guiCls, "getMobEffectSprite", "(Lnet/minecraft/core/Holder;)Lnet/minecraft/resources/Identifier;",
                Opcodes.INVOKESTATIC, "net/minecraft/client/gui/Hud", "getMobEffectSprite",
                "(Lnet/minecraft/core/Holder;)Lnet/minecraft/resources/Identifier;", false);

        registerMethod(
                "net/minecraft/client/gui/components/BossHealthOverlay",
                "getEvents", "()Ljava/util/Map;",
                Opcodes.INVOKESTATIC, cs, "getBossOverlayEvents",
                "(Lnet/minecraft/client/gui/components/BossHealthOverlay;)Ljava/util/Map;", false
        );

        String tfDesc = "Lnet/minecraft/world/item/TooltipFlag;";
        for (String tfOwner : new String[]{
                "net/minecraft/world/item/TooltipFlag",
                "net/minecraft/world/item/TooltipFlag$Default"
        }) {
            registerMethod(tfOwner, "hasShiftDown", "()Z",
                    Opcodes.INVOKESTATIC, wg, "tooltipFlagHasShiftDown", "(" + tfDesc + ")Z", false);
            registerMethod(tfOwner, "hasControlDown", "()Z",
                    Opcodes.INVOKESTATIC, wg, "tooltipFlagHasControlDown", "(" + tfDesc + ")Z", false);
            registerMethod(tfOwner, "hasAltDown", "()Z",
                    Opcodes.INVOKESTATIC, wg, "tooltipFlagHasAltDown", "(" + tfDesc + ")Z", false);
        }

        registerMethod(
                "net/minecraft/client/KeyMapping", "getKeyModifier",
                "()Lio/github/mcbridge/shim/forge/LegacyClientExtensionsAndGuiBridge$KeyModifier;",
                Opcodes.INVOKESTATIC, cs, "getKeyMappingModifier",
                "(Lnet/minecraft/client/KeyMapping;)Lio/github/mcbridge/shim/forge/LegacyClientExtensionsAndGuiBridge$KeyModifier;", false
        );
        registerMethod(
                "net/minecraft/client/KeyMapping", "matchesMouse", "(I)Z",
                Opcodes.INVOKESTATIC, cs, "keyMappingMatchesMouse",
                "(Lnet/minecraft/client/KeyMapping;I)Z", false
        );

        // v35 / v70: RegistryAccess / HolderLookup.Provider, JigsawBlock, ServerLevel.getStructureManager, CompoundTag & ListTag
        String rkArgDesc = "Lnet/minecraft/resources/ResourceKey;";
        for (String raOwner : new String[]{
                "net/minecraft/core/RegistryAccess",
                "net/minecraft/core/RegistryAccess$Frozen"
        }) {
            registerMethod(raOwner, "registryOrThrow", "(" + rkArgDesc + ")Lnet/minecraft/core/Registry;",
                    Opcodes.INVOKESTATIC, wg, "lookupRegistryOrThrow",
                    "(Lnet/minecraft/core/RegistryAccess;" + rkArgDesc + ")Lnet/minecraft/core/Registry;", false);
            registerMethod(raOwner, "lookupOrThrow", "(" + rkArgDesc + ")Lnet/minecraft/core/Registry;",
                    Opcodes.INVOKESTATIC, wg, "lookupRegistryOrThrow",
                    "(Lnet/minecraft/core/RegistryAccess;" + rkArgDesc + ")Lnet/minecraft/core/Registry;", false);
            registerMethod(raOwner, "registry", "(" + rkArgDesc + ")Ljava/util/Optional;",
                    Opcodes.INVOKESTATIC, wg, "lookupRegistry",
                    "(Lnet/minecraft/core/RegistryAccess;" + rkArgDesc + ")Ljava/util/Optional;", false);
            registerMethod(raOwner, "lookup", "(" + rkArgDesc + ")Ljava/util/Optional;",
                    Opcodes.INVOKESTATIC, wg, "lookupRegistry",
                    "(Lnet/minecraft/core/RegistryAccess;" + rkArgDesc + ")Ljava/util/Optional;", false);
            registerMethod(raOwner, "holderOrThrow", "(" + rkArgDesc + ")Lnet/minecraft/core/Holder;",
                    Opcodes.INVOKESTATIC, wg, "getProviderHolderOrThrow",
                    "(Lnet/minecraft/core/HolderGetter$Provider;" + rkArgDesc + ")Lnet/minecraft/core/Holder;", false);
        }
        registerMethod("net/minecraft/core/HolderLookup$Provider", "lookupOrThrow",
                "(" + rkArgDesc + ")Lnet/minecraft/core/HolderLookup$RegistryLookup;",
                Opcodes.INVOKESTATIC, wg, "lookupProviderOrThrow",
                "(Lnet/minecraft/core/HolderLookup$Provider;" + rkArgDesc + ")Lnet/minecraft/core/HolderLookup$RegistryLookup;", false);
        registerMethod("net/minecraft/core/HolderLookup$Provider", "lookup", "(" + rkArgDesc + ")Ljava/util/Optional;",
                Opcodes.INVOKESTATIC, wg, "lookupProvider",
                "(Lnet/minecraft/core/HolderLookup$Provider;" + rkArgDesc + ")Ljava/util/Optional;", false);
        registerMethod("net/minecraft/core/HolderGetter$Provider", "lookupOrThrow",
                "(" + rkArgDesc + ")Lnet/minecraft/core/HolderGetter;",
                Opcodes.INVOKESTATIC, wg, "lookupGetterOrThrow",
                "(Lnet/minecraft/core/HolderGetter$Provider;" + rkArgDesc + ")Lnet/minecraft/core/HolderGetter;", false);
        registerMethod("net/minecraft/core/HolderGetter$Provider", "lookup", "(" + rkArgDesc + ")Ljava/util/Optional;",
                Opcodes.INVOKESTATIC, wg, "lookupGetter",
                "(Lnet/minecraft/core/HolderGetter$Provider;" + rkArgDesc + ")Ljava/util/Optional;", false);
        registerMethod("net/minecraft/core/HolderLookup$Provider", "holder", "(" + rkArgDesc + ")Ljava/util/Optional;",
                Opcodes.INVOKEINTERFACE, "net/minecraft/core/HolderLookup$Provider", "get", "(" + rkArgDesc + ")Ljava/util/Optional;", true);
        registerMethod("net/minecraft/core/HolderLookup$Provider", "holderOrThrow", "(" + rkArgDesc + ")Lnet/minecraft/core/Holder;",
                Opcodes.INVOKESTATIC, wg, "getProviderHolderOrThrow",
                "(Lnet/minecraft/core/HolderGetter$Provider;" + rkArgDesc + ")Lnet/minecraft/core/Holder;", false);

        String sbInfo = "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate$StructureBlockInfo;";
        registerMethod("net/minecraft/world/level/block/JigsawBlock", "canAttach",
                "(" + sbInfo + sbInfo + ")Z",
                Opcodes.INVOKESTATIC, wg, "jigsawCanAttach", "(" + sbInfo + sbInfo + ")Z", false);
        for (String poolOwner : new String[]{
                "net/minecraft/world/level/levelgen/structure/pools/StructurePoolElement",
                "net/minecraft/world/level/levelgen/structure/pools/SinglePoolElement",
                "net/minecraft/world/level/levelgen/structure/pools/LegacySinglePoolElement",
                "net/minecraft/world/level/levelgen/structure/pools/ListPoolElement",
                "net/minecraft/world/level/levelgen/structure/pools/EmptyPoolElement",
                "net/minecraft/world/level/levelgen/structure/pools/FeaturePoolElement"
        }) {
            registerMethod(
                    poolOwner, "getShuffledJigsawBlocks",
                    "(Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Rotation;Lnet/minecraft/util/RandomSource;)Ljava/util/List;",
                    Opcodes.INVOKESTATIC, wg, "getShuffledJigsawBlocksAsLegacy",
                    "(Lnet/minecraft/world/level/levelgen/structure/pools/StructurePoolElement;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Rotation;Lnet/minecraft/util/RandomSource;)Ljava/util/List;",
                    false
            );
        }
        registerMethod("net/minecraft/server/level/ServerLevel", "getStructureManager",
                "()Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/server/level/ServerLevel", "getStructureTemplateManager",
                "()Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;", false);

        String nbtCls = "net/minecraft/nbt/CompoundTag";
        String nbtDesc = "L" + nbtCls + ";";
        String listTagCls = "net/minecraft/nbt/ListTag";
        String listTagDesc = "L" + listTagCls + ";";
        registerMethod(nbtCls, "getByte", "(Ljava/lang/String;)B", Opcodes.INVOKESTATIC, wg, "nbtGetByte", "(" + nbtDesc + "Ljava/lang/String;)B", false);
        registerMethod(nbtCls, "getShort", "(Ljava/lang/String;)S", Opcodes.INVOKESTATIC, wg, "nbtGetShort", "(" + nbtDesc + "Ljava/lang/String;)S", false);
        registerMethod(nbtCls, "getInt", "(Ljava/lang/String;)I", Opcodes.INVOKESTATIC, wg, "nbtGetInt", "(" + nbtDesc + "Ljava/lang/String;)I", false);
        registerMethod(nbtCls, "getLong", "(Ljava/lang/String;)J", Opcodes.INVOKESTATIC, wg, "nbtGetLong", "(" + nbtDesc + "Ljava/lang/String;)J", false);
        registerMethod(nbtCls, "getFloat", "(Ljava/lang/String;)F", Opcodes.INVOKESTATIC, wg, "nbtGetFloat", "(" + nbtDesc + "Ljava/lang/String;)F", false);
        registerMethod(nbtCls, "getDouble", "(Ljava/lang/String;)D", Opcodes.INVOKESTATIC, wg, "nbtGetDouble", "(" + nbtDesc + "Ljava/lang/String;)D", false);
        registerMethod(nbtCls, "getBoolean", "(Ljava/lang/String;)Z", Opcodes.INVOKESTATIC, wg, "nbtGetBoolean", "(" + nbtDesc + "Ljava/lang/String;)Z", false);
        registerMethod(nbtCls, "getString", "(Ljava/lang/String;)Ljava/lang/String;", Opcodes.INVOKESTATIC, wg, "nbtGetString", "(" + nbtDesc + "Ljava/lang/String;)Ljava/lang/String;", false);
        registerMethod(nbtCls, "getByteArray", "(Ljava/lang/String;)[B", Opcodes.INVOKESTATIC, wg, "nbtGetByteArray", "(" + nbtDesc + "Ljava/lang/String;)[B", false);
        registerMethod(nbtCls, "getIntArray", "(Ljava/lang/String;)[I", Opcodes.INVOKESTATIC, wg, "nbtGetIntArray", "(" + nbtDesc + "Ljava/lang/String;)[I", false);
        registerMethod(nbtCls, "getLongArray", "(Ljava/lang/String;)[J", Opcodes.INVOKESTATIC, wg, "nbtGetLongArray", "(" + nbtDesc + "Ljava/lang/String;)[J", false);
        registerMethod(nbtCls, "getCompound", "(Ljava/lang/String;)" + nbtDesc, Opcodes.INVOKEVIRTUAL, nbtCls, "getCompoundOrEmpty", "(Ljava/lang/String;)" + nbtDesc, false);
        registerMethod(nbtCls, "getList", "(Ljava/lang/String;I)" + listTagDesc, Opcodes.INVOKESTATIC, wg, "nbtGetList", "(" + nbtDesc + "Ljava/lang/String;I)" + listTagDesc, false);
        registerMethod(nbtCls, "getTagType", "(Ljava/lang/String;)B", Opcodes.INVOKESTATIC, wg, "nbtGetTagType", "(" + nbtDesc + "Ljava/lang/String;)B", false);
        registerMethod(nbtCls, "contains", "(Ljava/lang/String;I)Z", Opcodes.INVOKESTATIC, wg, "nbtContains", "(" + nbtDesc + "Ljava/lang/String;I)Z", false);
        registerMethod(nbtCls, "getAllKeys", "()Ljava/util/Set;", Opcodes.INVOKEVIRTUAL, nbtCls, "keySet", "()Ljava/util/Set;", false);
        registerMethod(nbtCls, "remove", "(Ljava/lang/String;)V", Opcodes.INVOKESTATIC, wg, "nbtRemoveVoid", "(" + nbtDesc + "Ljava/lang/String;)V", false);
        registerMethod(nbtCls, "putUUID", "(Ljava/lang/String;Ljava/util/UUID;)V", Opcodes.INVOKESTATIC, wg, "nbtPutUUID", "(" + nbtDesc + "Ljava/lang/String;Ljava/util/UUID;)V", false);
        registerMethod(nbtCls, "hasUUID", "(Ljava/lang/String;)Z", Opcodes.INVOKESTATIC, wg, "nbtHasUUID", "(" + nbtDesc + "Ljava/lang/String;)Z", false);
        registerMethod(nbtCls, "getUUID", "(Ljava/lang/String;)Ljava/util/UUID;", Opcodes.INVOKESTATIC, wg, "nbtGetUUID", "(" + nbtDesc + "Ljava/lang/String;)Ljava/util/UUID;", false);

        registerMethod(listTagCls, "getCompound", "(I)" + nbtDesc, Opcodes.INVOKEVIRTUAL, listTagCls, "getCompoundOrEmpty", "(I)" + nbtDesc, false);
        registerMethod(listTagCls, "getInt", "(I)I", Opcodes.INVOKESTATIC, wg, "nbtListGetInt", "(" + listTagDesc + "I)I", false);
        registerMethod(listTagCls, "getFloat", "(I)F", Opcodes.INVOKESTATIC, wg, "nbtListGetFloat", "(" + listTagDesc + "I)F", false);
        registerMethod(listTagCls, "getDouble", "(I)D", Opcodes.INVOKESTATIC, wg, "nbtListGetDouble", "(" + listTagDesc + "I)D", false);
        registerMethod(listTagCls, "getString", "(I)Ljava/lang/String;", Opcodes.INVOKESTATIC, wg, "nbtListGetString", "(" + listTagDesc + "I)Ljava/lang/String;", false);

        // v39: AI Goals & ProjectileUtil compatibility
        String eb = "io/github/mcbridge/shim/mc/LegacyEntityBridge";
        registerMethod(
                "net/minecraft/world/entity/projectile/ProjectileUtil", "getWeaponHoldingHand",
                "(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Predicate;)Lnet/minecraft/world/InteractionHand;",
                Opcodes.INVOKESTATIC, eb, "getWeaponHoldingHand",
                "(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Predicate;)Lnet/minecraft/world/InteractionHand;",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/ai/goal/GoalSelector", "getRunningGoals",
                "()Ljava/util/stream/Stream;",
                Opcodes.INVOKESTATIC, eb, "getRunningGoals",
                "(Lnet/minecraft/world/entity/ai/goal/GoalSelector;)Ljava/util/stream/Stream;",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/ai/goal/target/NearestAttackableTargetGoal", "vampirism$ignoreLineOfSight",
                "()V",
                Opcodes.INVOKESTATIC, eb, "ignoreTargetGoalLineOfSight",
                "(Lnet/minecraft/world/entity/ai/goal/target/TargetGoal;)V",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/ai/goal/target/TargetGoal", "vampirism$ignoreLineOfSight",
                "()V",
                Opcodes.INVOKESTATIC, eb, "ignoreTargetGoalLineOfSight",
                "(Lnet/minecraft/world/entity/ai/goal/target/TargetGoal;)V",
                false
        );
        registerConstructorFactory(
                "net/minecraft/world/entity/ai/goal/FollowOwnerGoal",
                "(Lnet/minecraft/world/entity/TamableAnimal;DFFZ)V",
                eb, "createFollowOwnerGoal",
                "(Lnet/minecraft/world/entity/TamableAnimal;DFFZ)Lnet/minecraft/world/entity/ai/goal/FollowOwnerGoal;"
        );
        registerConstructorFactory(
                "net/minecraft/world/entity/ai/goal/target/NonTameRandomTargetGoal",
                "(Lnet/minecraft/world/entity/TamableAnimal;Ljava/lang/Class;ZLjava/util/function/Predicate;)V",
                eb, "createNonTameRandomTargetGoal",
                "(Lnet/minecraft/world/entity/TamableAnimal;Ljava/lang/Class;ZLjava/util/function/Predicate;)Lnet/minecraft/world/entity/ai/goal/target/NonTameRandomTargetGoal;"
        );

        // v40: Entity, Villager, Animation, FenceGate & NeoForge extensions
        registerMethod(
                "net/minecraft/world/entity/projectile/ProjectileUtil", "getMobArrow",
                "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;F)Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;",
                Opcodes.INVOKESTATIC, eb, "getMobArrow",
                "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;F)Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/ai/attributes/AttributeInstance", "invokeGetModifiersOrEmpty",
                "(Lnet/minecraft/world/entity/ai/attributes/AttributeModifier$Operation;)Ljava/util/Collection;",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/world/entity/ai/attributes/AttributeInstance", "getModifiersOrEmpty",
                "(Lnet/minecraft/world/entity/ai/attributes/AttributeModifier$Operation;)Ljava/util/Collection;",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/AnimationState", "vampirism$startTick",
                "()I",
                Opcodes.INVOKESTATIC, eb, "getAnimationStartTick",
                "(Lnet/minecraft/world/entity/AnimationState;)I",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/WalkAnimationState", "oldSpeed",
                "()F",
                Opcodes.INVOKESTATIC, eb, "getWalkOldSpeed",
                "(Lnet/minecraft/world/entity/WalkAnimationState;)F",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/WalkAnimationState", "oldSpeed",
                "(F)V",
                Opcodes.INVOKESTATIC, eb, "setWalkOldSpeed",
                "(Lnet/minecraft/world/entity/WalkAnimationState;F)V",
                false
        );
        for (String eOwner : new String[]{
                "net/minecraft/world/entity/Entity",
                "net/minecraft/world/entity/LivingEntity",
                "net/minecraft/world/entity/Mob",
                "net/minecraft/world/entity/PathfinderMob"
        }) {
            registerMethod(
                    eOwner, "getClassification",
                    "(Z)Lnet/minecraft/world/entity/MobCategory;",
                    Opcodes.INVOKESTATIC, eb, "getMobClassification",
                    "(Lnet/minecraft/world/entity/Entity;Z)Lnet/minecraft/world/entity/MobCategory;",
                    false
            );
            registerMethod(
                    eOwner, "isAddedToLevel",
                    "()Z",
                    Opcodes.INVOKESTATIC, eb, "isAddedToLevel",
                    "(Lnet/minecraft/world/entity/Entity;)Z",
                    false
            );
            registerMethod(
                    eOwner, "revive",
                    "()V",
                    Opcodes.INVOKESTATIC, eb, "reviveEntity",
                    "(Lnet/minecraft/world/entity/Entity;)V",
                    false
            );
        }
        registerMethod(
                "net/minecraft/world/level/block/Block", "getFriction",
                "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)F",
                Opcodes.INVOKESTATIC, eb, "getBlockFriction",
                "(Lnet/minecraft/world/level/block/Block;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)F",
                false
        );
        for (String pOwner : new String[]{
                "net/minecraft/world/entity/player/Player",
                "net/minecraft/server/level/ServerPlayer",
                "net/minecraft/client/player/LocalPlayer"
        }) {
            registerMethod(
                    pOwner, "refreshDisplayName",
                    "()V",
                    Opcodes.INVOKESTATIC, eb, "refreshDisplayName",
                    "(Lnet/minecraft/world/entity/player/Player;)V",
                    false
            );
            registerMethod(
                    pOwner, "setForcedPose",
                    "(Lnet/minecraft/world/entity/Pose;)V",
                    Opcodes.INVOKESTATIC, eb, "setForcedPose",
                    "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Pose;)V",
                    false
            );
        }
        registerMethod(
                "net/minecraft/world/effect/MobEffectInstance", "factions$addProperty",
                "(Lnet/minecraft/resources/Identifier;)V",
                Opcodes.INVOKESTATIC, eb, "addEffectProperty",
                "(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/resources/Identifier;)V",
                false
        );
        registerMethod(
                "net/minecraft/server/network/ServerGamePacketListenerImpl", "send",
                "(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V",
                Opcodes.INVOKESTATIC, eb, "sendCustomPayload",
                "(Lnet/minecraft/server/network/ServerGamePacketListenerImpl;Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V",
                false
        );

        // v41: Level/ServerLevel/ClientLevel/LevelReader/BlockGetter + Custom Models & Renderers
        String cs41 = "io/github/mcbridge/shim/mc/LegacyClientShims";
        String ce = "io/github/mcbridge/shim/forge/LegacyClientExtensionsAndGuiBridge";
        String cr = "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge";

        for (String lr : new String[]{
                "net/minecraft/world/level/LevelReader",
                "net/minecraft/world/level/LevelAccessor",
                "net/minecraft/world/level/ServerLevelAccessor",
                "net/minecraft/world/level/Level",
                "net/minecraft/server/level/ServerLevel",
                "net/minecraft/client/multiplayer/ClientLevel"
        }) {
            registerMethod(lr, "isAreaLoaded", "(Lnet/minecraft/core/BlockPos;I)Z",
                    Opcodes.INVOKESTATIC, wg, "isAreaLoaded",
                    "(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;I)Z", false);
            registerMethod(lr, "getTimeOfDay", "(F)F",
                    Opcodes.INVOKESTATIC, wg, "getTimeOfDay",
                    "(Lnet/minecraft/world/level/LevelReader;F)F", false);
        }
        for (String lvl : new String[]{
                "net/minecraft/world/level/Level",
                "net/minecraft/server/level/ServerLevel",
                "net/minecraft/client/multiplayer/ClientLevel"
        }) {
            registerMethod(lvl, "getDayTime", "()J",
                    Opcodes.INVOKESTATIC, wg, "getDayTime",
                    "(Lnet/minecraft/world/level/Level;)J", false);
            registerMethod(lvl, "dayTime", "()J",
                    Opcodes.INVOKESTATIC, wg, "getDayTime",
                    "(Lnet/minecraft/world/level/Level;)J", false);
            registerMethod(lvl, "getPartEntities", "()Ljava/util/Collection;",
                    Opcodes.INVOKESTATIC, wg, "getPartEntities",
                    "(Lnet/minecraft/world/level/Level;)Ljava/util/Collection;", false);
            registerMethod(lvl, "isDay", "()Z",
                    Opcodes.INVOKESTATIC, wg, "isDay",
                    "(Lnet/minecraft/world/level/Level;)Z", false);
            registerMethod(lvl, "isNight", "()Z",
                    Opcodes.INVOKESTATIC, wg, "isNight",
                    "(Lnet/minecraft/world/level/Level;)Z", false);
            registerMethod(lvl, "getMoonPhase", "()I",
                    Opcodes.INVOKESTATIC, wg, "getMoonPhase",
                    "(Lnet/minecraft/world/level/Level;)I", false);
            registerMethod(lvl, "getMoonBrightness", "()F",
                    Opcodes.INVOKESTATIC, wg, "getMoonBrightness",
                    "(Lnet/minecraft/world/level/Level;)F", false);
            registerMethod(lvl, "getProfiler", "()Lnet/minecraft/util/profiling/ProfilerFiller;",
                    Opcodes.INVOKESTATIC, wg, "getLevelProfiler",
                    "(Lnet/minecraft/world/level/Level;)Lnet/minecraft/util/profiling/ProfilerFiller;", false);
            registerMethod(lvl, "getRecipeManager", "()Lnet/minecraft/world/item/crafting/RecipeManager;",
                    Opcodes.INVOKESTATIC, wg, "getLevelRecipeManager",
                    "(Lnet/minecraft/world/level/Level;)Lnet/minecraft/world/item/crafting/RecipeManager;", false);
            registerMethod(lvl, "getModelDataManager", "()L" + ce + "$ModelDataManager;",
                    Opcodes.INVOKESTATIC, wg, "getModelDataManager",
                    "(Lnet/minecraft/world/level/Level;)L" + ce + "$ModelDataManager;", false);
            registerMethod(lvl, "getAuxLightManager", "(Lnet/minecraft/core/BlockPos;)L" + cr + "$AuxiliaryLightManager;",
                    Opcodes.INVOKESTATIC, wg, "getAuxLightManager",
                    "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)L" + cr + "$AuxiliaryLightManager;", false);
            registerMethod(lvl, "getCapability",
                    "(L" + cr + "$BlockCapability;Lnet/minecraft/core/BlockPos;Ljava/lang/Object;)Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC, wg, "getBlockCapability",
                    "(Lnet/minecraft/world/level/Level;L" + cr + "$BlockCapability;Lnet/minecraft/core/BlockPos;Ljava/lang/Object;)Ljava/lang/Object;",
                    false);
            registerMethod(lvl, "getCapability",
                    "(L" + cr + "$BlockCapability;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;Ljava/lang/Object;)Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC, wg, "getBlockCapability",
                    "(Lnet/minecraft/world/level/Level;L" + cr + "$BlockCapability;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;Ljava/lang/Object;)Ljava/lang/Object;",
                    false);
            registerMethod(lvl, "fuelValues", "()Lio/github/mcbridge/shim/mc/LegacyVanillaTypesBridge$FuelValues;",
                    Opcodes.INVOKESTATIC, wg, "getLevelFuelValues",
                    "(Lnet/minecraft/world/level/Level;)Lio/github/mcbridge/shim/mc/LegacyVanillaTypesBridge$FuelValues;", false);
            registerMethod(lvl, "potionBrewing", "()Lio/github/mcbridge/shim/mc/LegacyVanillaTypesBridge$PotionBrewing;",
                    Opcodes.INVOKESTATIC, wg, "getLevelPotionBrewing",
                    "(Lnet/minecraft/world/level/Level;)Lio/github/mcbridge/shim/mc/LegacyVanillaTypesBridge$PotionBrewing;", false);
            registerMethod(lvl, "blockUpdated", "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;)V",
                    Opcodes.INVOKESTATIC, wg, "levelBlockUpdated",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;)V", false);
            registerMethod(lvl, "gameEvent", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/gameevent/GameEvent;Lnet/minecraft/core/BlockPos;)V",
                    Opcodes.INVOKESTATIC, wg, "levelGameEvent",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/gameevent/GameEvent;Lnet/minecraft/core/BlockPos;)V", false);
            registerMethod(lvl, "gameEvent", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/gameevent/GameEvent;Lnet/minecraft/world/phys/Vec3;)V",
                    Opcodes.INVOKESTATIC, wg, "levelGameEvent",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/gameevent/GameEvent;Lnet/minecraft/world/phys/Vec3;)V", false);
            registerMethod(lvl, "gameEvent", "(Lnet/minecraft/world/level/gameevent/GameEvent;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/gameevent/GameEvent$Context;)V",
                    Opcodes.INVOKESTATIC, wg, "levelGameEvent",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/gameevent/GameEvent;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/gameevent/GameEvent$Context;)V", false);
            registerMethod(lvl, "getNearbyEntities", "(Ljava/lang/Class;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;",
                    Opcodes.INVOKESTATIC, wg, "levelGetNearbyEntities",
                    "(Lnet/minecraft/world/level/Level;Ljava/lang/Class;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;", false);
            registerMethod(lvl, "getNearestEntity", "(Ljava/lang/Class;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;DDDLnet/minecraft/world/phys/AABB;)Lnet/minecraft/world/entity/LivingEntity;",
                    Opcodes.INVOKESTATIC, wg, "levelGetNearestEntity",
                    "(Lnet/minecraft/world/level/Level;Ljava/lang/Class;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;DDDLnet/minecraft/world/phys/AABB;)Lnet/minecraft/world/entity/LivingEntity;", false);
            registerMethod(lvl, "getNearestEntity", "(Ljava/util/List;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;DDD)Lnet/minecraft/world/entity/LivingEntity;",
                    Opcodes.INVOKESTATIC, wg, "levelGetNearestEntityList",
                    "(Lnet/minecraft/world/level/Level;Ljava/util/List;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;DDD)Lnet/minecraft/world/entity/LivingEntity;", false);
            registerMethod(lvl, "getNearestPlayer", "(Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/entity/player/Player;",
                    Opcodes.INVOKESTATIC, wg, "levelGetNearestPlayer",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/entity/player/Player;", false);
            registerMethod(lvl, "mayInteract", "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;)Z",
                    Opcodes.INVOKESTATIC, wg, "levelMayInteract",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;)Z", false);
            registerMethod(lvl, "addParticle", "(Lnet/minecraft/core/particles/ParticleOptions;ZDDDDDD)V",
                    Opcodes.INVOKESTATIC, wg, "levelAddParticle",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/particles/ParticleOptions;ZDDDDDD)V", false);
            registerMethod(lvl, "playSound", "(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FF)V",
                    Opcodes.INVOKESTATIC, wg, "levelPlaySound",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FF)V", false);
            registerMethod(lvl, "playSeededSound", "(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
                    Opcodes.INVOKESTATIC, wg, "levelPlaySeededSound",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V", false);
            registerMethod(lvl, "explode", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/level/ExplosionDamageCalculator;Lnet/minecraft/world/phys/Vec3;FZLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;",
                    Opcodes.INVOKESTATIC, wg, "levelExplodeVec3",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/level/ExplosionDamageCalculator;Lnet/minecraft/world/phys/Vec3;FZLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;", false);
        }
        registerMethod("net/minecraft/world/level/BlockGetter", "getAuxLightManager",
                "(Lnet/minecraft/core/BlockPos;)L" + cr + "$AuxiliaryLightManager;",
                Opcodes.INVOKESTATIC, wg, "getAuxLightManager",
                "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)L" + cr + "$AuxiliaryLightManager;", false);
        registerMethod("net/minecraft/server/level/ServerLevel", "sendParticles",
                "(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/particles/ParticleOptions;ZDDDIDDDD)Z",
                Opcodes.INVOKESTATIC, wg, "serverSendParticles",
                "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/particles/ParticleOptions;ZDDDIDDDD)Z", false);
        registerMethod("net/minecraft/server/level/ServerLevel", "holderOrThrow",
                "(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/core/Holder;",
                Opcodes.INVOKESTATIC, wg, "serverHolderOrThrow",
                "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/core/Holder;", false);
        registerMethod("net/minecraft/server/level/ServerLevel", "isNaturalSpawningAllowed",
                "(Lnet/minecraft/world/level/ChunkPos;)Z",
                Opcodes.INVOKESTATIC, wg, "serverIsNaturalSpawningAllowed",
                "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/ChunkPos;)Z", false);
        registerMethod("net/minecraft/server/level/ServerLevel", "getSharedSpawnPos",
                "()Lnet/minecraft/core/BlockPos;",
                Opcodes.INVOKESTATIC, wg, "serverGetSharedSpawnPos",
                "(Lnet/minecraft/server/level/ServerLevel;)Lnet/minecraft/core/BlockPos;", false);
        registerMethod("net/minecraft/server/level/ServerLevel", "setWeatherParameters", "(IIZZ)V",
                Opcodes.INVOKESTATIC, wg, "serverSetWeatherParameters",
                "(Lnet/minecraft/server/level/ServerLevel;IIZZ)V", false);
        registerMethod("net/minecraft/server/level/ServerLevel", "explode",
                "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/level/ExplosionDamageCalculator;DDDFZLnet/minecraft/world/level/Level$ExplosionInteraction;ZLnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/core/Holder;)Lnet/minecraft/world/level/Explosion;",
                Opcodes.INVOKESTATIC, wg, "serverExplodeFull",
                "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/level/ExplosionDamageCalculator;DDDFZLnet/minecraft/world/level/Level$ExplosionInteraction;ZLnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/core/Holder;)Lnet/minecraft/world/level/Explosion;", false);

        // Client blockstate/item/special model & SubmitNodeCollector bridges
        registerMethod("net/minecraft/client/resources/model/cuboid/FaceBakery", "bakeQuad",
                "(Lnet/minecraft/client/resources/model/ModelBaker;Lorg/joml/Vector3fc;Lorg/joml/Vector3fc;Lnet/minecraft/client/resources/model/cuboid/CuboidFace;Lnet/minecraft/client/resources/model/sprite/Material$Baked;Lnet/minecraft/core/Direction;Lnet/minecraft/client/renderer/block/dispatch/ModelState;Lnet/minecraft/client/resources/model/cuboid/CuboidRotation;ZI)Lnet/minecraft/client/resources/model/geometry/BakedQuad;",
                Opcodes.INVOKESTATIC, cs41, "bakeQuadWithShade",
                "(Lnet/minecraft/client/resources/model/ModelBaker;Lorg/joml/Vector3fc;Lorg/joml/Vector3fc;Lnet/minecraft/client/resources/model/cuboid/CuboidFace;Lnet/minecraft/client/resources/model/sprite/Material$Baked;Lnet/minecraft/core/Direction;Lnet/minecraft/client/renderer/block/dispatch/ModelState;Lnet/minecraft/client/resources/model/cuboid/CuboidRotation;ZI)Lnet/minecraft/client/resources/model/geometry/BakedQuad;", false);
        registerMethod("net/minecraft/client/resources/model/cuboid/FaceBakery", "bakeQuad",
                "(Lnet/minecraft/client/resources/model/ModelBaker$Interner;Lorg/joml/Vector3fc;Lorg/joml/Vector3fc;Lnet/minecraft/client/resources/model/cuboid/CuboidFace$UVs;Lcom/mojang/math/Quadrant;Lnet/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo;Lnet/minecraft/core/Direction;Lnet/minecraft/client/renderer/block/dispatch/ModelState;Lnet/minecraft/client/resources/model/cuboid/CuboidRotation;L" + ce + "$ExtraFaceData;)Lnet/minecraft/client/resources/model/geometry/BakedQuad;",
                Opcodes.INVOKESTATIC, cs41, "bakeQuadWithExtraData",
                "(Lnet/minecraft/client/resources/model/ModelBaker$Interner;Lorg/joml/Vector3fc;Lorg/joml/Vector3fc;Lnet/minecraft/client/resources/model/cuboid/CuboidFace$UVs;Lcom/mojang/math/Quadrant;Lnet/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo;Lnet/minecraft/core/Direction;Lnet/minecraft/client/renderer/block/dispatch/ModelState;Lnet/minecraft/client/resources/model/cuboid/CuboidRotation;L" + ce + "$ExtraFaceData;)Lnet/minecraft/client/resources/model/geometry/BakedQuad;", false);
        registerConstructorFactory("net/minecraft/client/resources/model/cuboid/CuboidFace",
                "(Lnet/minecraft/core/Direction;ILjava/lang/String;Lnet/minecraft/client/resources/model/cuboid/CuboidFace$UVs;Lcom/mojang/math/Quadrant;L" + ce + "$ExtraFaceData;Lorg/apache/commons/lang3/mutable/MutableObject;)V",
                cs41, "createCuboidFace",
                "(Lnet/minecraft/core/Direction;ILjava/lang/String;Lnet/minecraft/client/resources/model/cuboid/CuboidFace$UVs;Lcom/mojang/math/Quadrant;L" + ce + "$ExtraFaceData;Lorg/apache/commons/lang3/mutable/MutableObject;)Lnet/minecraft/client/resources/model/cuboid/CuboidFace;");
        registerMethod("net/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo", "of",
                "(Lnet/minecraft/client/resources/model/sprite/Material$Baked;Lcom/mojang/blaze3d/platform/Transparency;IZIZ)Lnet/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo;",
                Opcodes.INVOKESTATIC, cs41, "createMaterialInfo",
                "(Lnet/minecraft/client/resources/model/sprite/Material$Baked;Lcom/mojang/blaze3d/platform/Transparency;IZIZ)Lnet/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo;", false);
        registerMethod("net/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo", "shade", "()Z",
                Opcodes.INVOKESTATIC, cs41, "materialInfoShade",
                "(Lnet/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo;)Z", false);
        registerMethod("net/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo", "ambientOcclusion", "()Z",
                Opcodes.INVOKESTATIC, cs41, "materialInfoAmbientOcclusion",
                "(Lnet/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo;)Z", false);
        registerMethod("net/minecraft/client/renderer/block/dispatch/BlockStateModel", "collectParts",
                "(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/util/RandomSource;Ljava/util/List;)V",
                Opcodes.INVOKESTATIC, cs41, "collectBlockStateModelParts",
                "(Lnet/minecraft/client/renderer/block/dispatch/BlockStateModel;Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/util/RandomSource;Ljava/util/List;)V", false);
        registerMethod("net/minecraft/client/renderer/block/dispatch/BlockStateModel", "particleMaterial",
                "(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/client/resources/model/sprite/Material$Baked;",
                Opcodes.INVOKESTATIC, cs41, "blockStateModelParticleMaterial",
                "(Lnet/minecraft/client/renderer/block/dispatch/BlockStateModel;Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/client/resources/model/sprite/Material$Baked;", false);
        registerMethod("net/minecraft/client/renderer/block/dispatch/BlockStateModel", "materialFlags",
                "(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)I",
                Opcodes.INVOKESTATIC, cs41, "blockStateModelMaterialFlags",
                "(Lnet/minecraft/client/renderer/block/dispatch/BlockStateModel;Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)I", false);
        registerMethod("net/minecraft/world/level/block/Block", "shouldRenderFace",
                "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Z",
                Opcodes.INVOKESTATIC, cs41, "shouldRenderBlockFace",
                "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Z", false);
        registerMethod("net/minecraft/client/Minecraft", "getBlockModelResolver",
                "()Lnet/minecraft/client/renderer/block/BlockModelResolver;",
                Opcodes.INVOKESTATIC, cs41, "getBlockModelResolver",
                "(Lnet/minecraft/client/Minecraft;)Lnet/minecraft/client/renderer/block/BlockModelResolver;", false);
        registerMethod("net/minecraft/client/resources/model/ModelManager", "getStandaloneModel",
                "(L" + ce + "$StandaloneModelKey;)Ljava/lang/Object;",
                Opcodes.INVOKESTATIC, cs41, "getStandaloneModel",
                "(Lnet/minecraft/client/resources/model/ModelManager;L" + ce + "$StandaloneModelKey;)Ljava/lang/Object;", false);
        registerConstructorFactory("net/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo",
                "(Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;Lnet/minecraft/client/renderer/rendertype/RenderType;IZIZ)V",
                cs41, "createMaterialInfoLegacy",
                "(Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;Lnet/minecraft/client/renderer/rendertype/RenderType;IZIZ)Lnet/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo;");

        for (String snc : new String[]{
                "net/minecraft/client/renderer/SubmitNodeCollector",
                "net/minecraft/client/renderer/OrderedSubmitNodeCollector"
        }) {
            registerMethod(snc, "submitModel",
                    "(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/resources/Identifier;IIILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V",
                    Opcodes.INVOKESTATIC, cs41, "submitModelById",
                    "(Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/resources/Identifier;IIILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V", false);
            registerMethod(snc, "submitModel",
                    "(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V",
                    Opcodes.INVOKESTATIC, cs41, "submitModelByType",
                    "(Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V", false);
            registerMethod(snc, "submitModel",
                    "(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/TextureAtlasSprite;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V",
                    Opcodes.INVOKESTATIC, cs41, "submitModelWithSprite",
                    "(Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/TextureAtlasSprite;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V", false);
            registerMethod(snc, "submitModel",
                    "(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;IIILnet/minecraft/client/resources/model/sprite/SpriteId;Lnet/minecraft/client/resources/model/sprite/SpriteGetter;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V",
                    Opcodes.INVOKESTATIC, cs41, "submitModelWithSpriteId",
                    "(Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;IIILnet/minecraft/client/resources/model/sprite/SpriteId;Lnet/minecraft/client/resources/model/sprite/SpriteGetter;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V", false);
            registerMethod(snc, "submitModelPart",
                    "(Lnet/minecraft/client/model/geom/ModelPart;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IILnet/minecraft/client/renderer/texture/TextureAtlasSprite;)V",
                    Opcodes.INVOKESTATIC, cs41, "submitModelPartWithSprite",
                    "(Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;Lnet/minecraft/client/model/geom/ModelPart;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IILnet/minecraft/client/renderer/texture/TextureAtlasSprite;)V", false);
            registerMethod(snc, "submitModelPart",
                    "(Lnet/minecraft/client/model/geom/ModelPart;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IILnet/minecraft/client/renderer/texture/TextureAtlasSprite;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V",
                    Opcodes.INVOKESTATIC, cs41, "submitModelPartWithSpriteOverlay",
                    "(Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;Lnet/minecraft/client/model/geom/ModelPart;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IILnet/minecraft/client/renderer/texture/TextureAtlasSprite;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V", false);
            registerMethod(snc, "submitMultiLayerBlockModel",
                    "(Lcom/mojang/blaze3d/vertex/PoseStack;Ljava/util/List;Z[IIII)V",
                    Opcodes.INVOKESTATIC, cs41, "submitMultiLayerBlockModel",
                    "(Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;Lcom/mojang/blaze3d/vertex/PoseStack;Ljava/util/List;Z[IIII)V", false);
            registerMethod(snc, "submitBreakingBlockModel",
                    "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/block/dispatch/BlockStateModel;JI)V",
                    Opcodes.INVOKESTATIC, cs41, "submitBreakingBlockModel",
                    "(Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/block/dispatch/BlockStateModel;JI)V", false);
            registerMethod(snc, "submitNameTag",
                    "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/phys/Vec3;ILnet/minecraft/network/chat/Component;ZIDLnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
                    Opcodes.INVOKESTATIC, cs41, "submitNameTagLegacy",
                    "(Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/phys/Vec3;ILnet/minecraft/network/chat/Component;ZIDLnet/minecraft/client/renderer/state/level/CameraRenderState;)V", false);
            registerMethod(snc, "submitMovingBlock",
                    "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/block/MovingBlockRenderState;)V",
                    Opcodes.INVOKESTATIC, cs41, "submitMovingBlockLegacy",
                    "(Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/block/MovingBlockRenderState;)V", false);
        }

        for (String lazyOwner : new String[]{
                "net/neoforged/neoforge/common/util/Lazy",
                "net/minecraftforge/common/util/Lazy",
                cr + "$Lazy"
        }) {
            registerMethod(lazyOwner, "get", "()Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC, cr, "lazyGet",
                    "(L" + cr + "$Lazy;)Ljava/lang/Object;", false);
            registerMethod(lazyOwner, "of", "(Ljava/util/function/Supplier;)L" + cr + "$Lazy;",
                    Opcodes.INVOKESTATIC, cr, "lazyOf",
                    "(Ljava/util/function/Supplier;)L" + cr + "$Lazy;", false);
            registerMethod(lazyOwner, "concurrentOf", "(Ljava/util/function/Supplier;)L" + cr + "$Lazy;",
                    Opcodes.INVOKESTATIC, cr, "lazyOf",
                    "(Ljava/util/function/Supplier;)L" + cr + "$Lazy;", false);
        }

        String wgNet = "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge";
        String bufReaderDesc = "L" + wgNet + "$BufReader;";
        String bufWriterDesc = "L" + wgNet + "$BufWriter;";
        for (String bufCls : new String[]{
                "net/minecraft/network/FriendlyByteBuf",
                "net/minecraft/network/RegistryFriendlyByteBuf"
        }) {
            registerMethod(bufCls, "writeCollection",
                    "(Ljava/util/Collection;" + bufWriterDesc + ")V",
                    Opcodes.INVOKESTATIC, wgNet, "writeBufCollection",
                    "(Lnet/minecraft/network/FriendlyByteBuf;Ljava/util/Collection;" + bufWriterDesc + ")V", false);
            registerMethod(bufCls, "readList",
                    "(" + bufReaderDesc + ")Ljava/util/List;",
                    Opcodes.INVOKESTATIC, wgNet, "readBufList",
                    "(Lnet/minecraft/network/FriendlyByteBuf;" + bufReaderDesc + ")Ljava/util/List;", false);
            registerMethod(bufCls, "writeOptional",
                    "(Ljava/util/Optional;" + bufWriterDesc + ")V",
                    Opcodes.INVOKESTATIC, wgNet, "writeBufOptional",
                    "(Lnet/minecraft/network/FriendlyByteBuf;Ljava/util/Optional;" + bufWriterDesc + ")V", false);
            registerMethod(bufCls, "readOptional",
                    "(" + bufReaderDesc + ")Ljava/util/Optional;",
                    Opcodes.INVOKESTATIC, wgNet, "readBufOptional",
                    "(Lnet/minecraft/network/FriendlyByteBuf;" + bufReaderDesc + ")Ljava/util/Optional;", false);
            registerMethod(bufCls, "writeMap",
                    "(Ljava/util/Map;" + bufWriterDesc + bufWriterDesc + ")V",
                    Opcodes.INVOKESTATIC, wgNet, "writeBufMap",
                    "(Lnet/minecraft/network/FriendlyByteBuf;Ljava/util/Map;" + bufWriterDesc + bufWriterDesc + ")V", false);
            registerMethod(bufCls, "readMap",
                    "(" + bufReaderDesc + bufReaderDesc + ")Ljava/util/Map;",
                    Opcodes.INVOKESTATIC, wgNet, "readBufMap",
                    "(Lnet/minecraft/network/FriendlyByteBuf;" + bufReaderDesc + bufReaderDesc + ")Ljava/util/Map;", false);
        }

        registerMethod(
                "net/minecraft/world/entity/SpawnPlacementType", "create",
                "(Ljava/lang/String;L" + cr + "$TriPredicate;)Lnet/minecraft/world/entity/SpawnPlacementType;",
                Opcodes.INVOKESTATIC, cr, "createSpawnPlacementType",
                "(Ljava/lang/String;L" + cr + "$TriPredicate;)Lnet/minecraft/world/entity/SpawnPlacementType;",
                false
        );

        // v46: SynchedEntityData.define + Mth.sin/cos + Keyframe + Entity/Worldgen/Item/Client runtime shims
        String eb46 = "io/github/mcbridge/shim/mc/LegacyEntityBridge";
        String vt46 = "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge";
        String cs46 = "io/github/mcbridge/shim/mc/LegacyClientShims";

        registerMethod("net/minecraft/network/syncher/SynchedEntityData", "define",
                "(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V",
                Opcodes.INVOKESTATIC, eb46, "defineSynchedData",
                "(Lnet/minecraft/network/syncher/SynchedEntityData;Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V", false);
        registerMethod("net/minecraft/util/Mth", "sin", "(F)F",
                Opcodes.INVOKESTATIC, vt46, "mthSin", "(F)F", false);
        registerMethod("net/minecraft/util/Mth", "cos", "(F)F",
                Opcodes.INVOKESTATIC, vt46, "mthCos", "(F)F", false);
        registerConstructorFactory("net/minecraft/client/animation/Keyframe",
                "(FLorg/joml/Vector3f;Lnet/minecraft/client/animation/AnimationChannel$Interpolation;)V",
                cs46, "createKeyframe",
                "(FLorg/joml/Vector3f;Lnet/minecraft/client/animation/AnimationChannel$Interpolation;)Lnet/minecraft/client/animation/Keyframe;");
        registerMethod("net/minecraft/world/entity/EntityType", "create",
                "(Lnet/minecraft/world/level/Level;)Lnet/minecraft/world/entity/Entity;",
                Opcodes.INVOKESTATIC, eb46, "createEntity",
                "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/level/Level;)Lnet/minecraft/world/entity/Entity;", false);
        registerConstructorFactory("net/minecraft/world/level/biome/MobSpawnSettings$SpawnerData",
                "(Lnet/minecraft/world/entity/EntityType;III)V",
                wgNet, "createSpawnerData",
                "(Lnet/minecraft/world/entity/EntityType;III)Lnet/minecraft/world/level/biome/MobSpawnSettings$SpawnerData;");
        registerConstructorFactory("net/minecraft/world/level/biome/MobSpawnSettings$SpawnerData",
                "(Lnet/minecraft/world/entity/EntityType;II)V",
                wgNet, "createSpawnerData",
                "(Lnet/minecraft/world/entity/EntityType;II)Lnet/minecraft/world/level/biome/MobSpawnSettings$SpawnerData;");
        for (String regOwner : new String[]{
                "net/minecraft/core/Registry",
                "net/minecraft/core/DefaultedRegistry",
                "net/minecraft/core/MappedRegistry",
                "net/minecraft/core/HolderLookup$RegistryLookup"
        }) {
            registerMethod(regOwner, "getHolderOrThrow",
                    "(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/core/Holder$Reference;",
                    Opcodes.INVOKESTATIC, wgNet, "registryGetHolderOrThrow",
                    "(Lnet/minecraft/core/Registry;Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/core/Holder$Reference;", false);
        }
        registerMethod("net/minecraft/world/InteractionResult", "sidedSuccess", "(Z)Lnet/minecraft/world/InteractionResult;",
                Opcodes.INVOKESTATIC, vt46, "interactionSidedSuccess", "(Z)Lnet/minecraft/world/InteractionResult;", false);
        registerConstructorFactory("net/minecraft/core/BlockPos", "(Lnet/minecraft/core/Vec3i;)V",
                vt46, "blockPosOf", "(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/core/BlockPos;");
        registerMethod("net/minecraft/world/entity/WalkAnimationState", "update", "(FF)V",
                Opcodes.INVOKESTATIC, eb46, "updateWalkAnimation",
                "(Lnet/minecraft/world/entity/WalkAnimationState;FF)V", false);
        registerMethod("net/minecraft/world/entity/LivingEntity", "getSlotForHand",
                "(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/entity/EquipmentSlot;",
                Opcodes.INVOKESTATIC, eb46, "getSlotForHand",
                "(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/entity/EquipmentSlot;", false);
        for (String playerOwner : new String[]{
                "net/minecraft/world/entity/player/Player",
                "net/minecraft/server/level/ServerPlayer",
                "net/minecraft/client/player/LocalPlayer",
                "net/minecraft/client/player/AbstractClientPlayer"
        }) {
            registerMethod(playerOwner, "displayClientMessage", "(Lnet/minecraft/network/chat/Component;Z)V",
                    Opcodes.INVOKESTATIC, eb46, "displayClientMessage",
                    "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/network/chat/Component;Z)V", false);
        }
        registerMethod("net/minecraft/world/item/ItemCooldowns", "addCooldown", "(Lnet/minecraft/world/item/Item;I)V",
                Opcodes.INVOKESTATIC, vt46, "addItemCooldown",
                "(Lnet/minecraft/world/item/ItemCooldowns;Lnet/minecraft/world/item/Item;I)V", false);
        registerMethod("net/minecraft/world/item/ItemCooldowns", "isOnCooldown", "(Lnet/minecraft/world/item/Item;)Z",
                Opcodes.INVOKESTATIC, vt46, "isItemOnCooldown",
                "(Lnet/minecraft/world/item/ItemCooldowns;Lnet/minecraft/world/item/Item;)Z", false);
        registerMethod("net/minecraft/world/item/ItemStack", "getTag", "()Lnet/minecraft/nbt/CompoundTag;",
                Opcodes.INVOKESTATIC, vt46, "getItemStackTag",
                "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/nbt/CompoundTag;", false);
        registerMethod("net/minecraft/world/item/ItemStack", "getOrCreateTag", "()Lnet/minecraft/nbt/CompoundTag;",
                Opcodes.INVOKESTATIC, vt46, "getOrCreateItemStackTag",
                "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/nbt/CompoundTag;", false);
        registerMethod("net/minecraft/world/item/ItemStack", "getTagElement", "(Ljava/lang/String;)Lnet/minecraft/nbt/CompoundTag;",
                Opcodes.INVOKESTATIC, vt46, "getItemStackTagElement",
                "(Lnet/minecraft/world/item/ItemStack;Ljava/lang/String;)Lnet/minecraft/nbt/CompoundTag;", false);
        registerMethod("net/minecraft/world/item/ItemStack", "setTag", "(Lnet/minecraft/nbt/CompoundTag;)V",
                Opcodes.INVOKESTATIC, vt46, "setItemStackTag",
                "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/nbt/CompoundTag;)V", false);
        registerMethod("net/minecraft/world/item/ItemStack", "hasTag", "()Z",
                Opcodes.INVOKESTATIC, vt46, "hasItemStackTag",
                "(Lnet/minecraft/world/item/ItemStack;)Z", false);
        registerMethod("net/minecraft/world/item/ItemStack", "setHoverName",
                "(Lnet/minecraft/network/chat/Component;)Lnet/minecraft/world/item/ItemStack;",
                Opcodes.INVOKESTATIC, vt46, "setItemStackHoverName",
                "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/network/chat/Component;)Lnet/minecraft/world/item/ItemStack;", false);
        registerMethod("net/minecraft/world/item/ItemStack", "hurtAndBreak",
                "(ILnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;)V",
                Opcodes.INVOKESTATIC, vt46, "hurtAndBreak",
                "(Lnet/minecraft/world/item/ItemStack;ILnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;)V", false);
        registerMethod("net/minecraft/world/item/Item", "isEdible", "()Z",
                Opcodes.INVOKESTATIC, vt46, "isItemEdible", "(Lnet/minecraft/world/item/Item;)Z", false);
        registerMethod("net/minecraft/world/item/ItemStack", "isEdible", "()Z",
                Opcodes.INVOKESTATIC, vt46, "isItemStackEdible", "(Lnet/minecraft/world/item/ItemStack;)Z", false);
        registerMethod("net/minecraft/world/item/Item", "getFoodProperties", "()Lnet/minecraft/world/food/FoodProperties;",
                Opcodes.INVOKESTATIC, vt46, "getItemFoodProperties",
                "(Lnet/minecraft/world/item/Item;)Lnet/minecraft/world/food/FoodProperties;", false);
        registerMethod("net/minecraft/world/item/Item", "getFoodProperties",
                "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/food/FoodProperties;",
                Opcodes.INVOKESTATIC, vt46, "getItemFoodProperties",
                "(Lnet/minecraft/world/item/Item;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/food/FoodProperties;", false);
        registerMethod("net/minecraft/world/item/ItemStack", "getFoodProperties",
                "(Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/food/FoodProperties;",
                Opcodes.INVOKESTATIC, vt46, "getItemStackFoodProperties",
                "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/food/FoodProperties;", false);

        registerMethod("net/minecraft/client/Camera", "getPosition", "()Lnet/minecraft/world/phys/Vec3;",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/client/Camera", "position", "()Lnet/minecraft/world/phys/Vec3;", false);
        registerMethod("net/minecraft/client/Camera", "getXRot", "()F",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/client/Camera", "xRot", "()F", false);
        registerMethod("net/minecraft/client/Camera", "getYRot", "()F",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/client/Camera", "yRot", "()F", false);
        registerMethod("net/minecraft/client/renderer/GameRenderer", "getMainCamera", "()Lnet/minecraft/client/Camera;",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/client/renderer/GameRenderer", "mainCamera", "()Lnet/minecraft/client/Camera;", false);
        for (String rtOwner : new String[]{
                "net/minecraft/client/renderer/rendertype/RenderTypes",
                "net/minecraft/client/renderer/rendertype/RenderType",
                "net/minecraft/client/renderer/RenderType"
        }) {
            registerMethod(rtOwner, "entityCutoutNoCull",
                    "(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;",
                    Opcodes.INVOKESTATIC, cs46, "entityCutoutNoCull",
                    "(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;", false);
            registerMethod(rtOwner, "entityCutoutNoCull",
                    "(Lnet/minecraft/resources/Identifier;Z)Lnet/minecraft/client/renderer/rendertype/RenderType;",
                    Opcodes.INVOKESTATIC, cs46, "entityCutoutNoCull",
                    "(Lnet/minecraft/resources/Identifier;Z)Lnet/minecraft/client/renderer/rendertype/RenderType;", false);
        }
        String vcDesc = "Lcom/mojang/blaze3d/vertex/VertexConsumer;";
        for (String vcOwner : new String[]{
                "com/mojang/blaze3d/vertex/VertexConsumer",
                "com/mojang/blaze3d/vertex/BufferBuilder"
        }) {
            registerMethod(vcOwner, "endVertex", "()V",
                    Opcodes.INVOKESTATIC, cs46, "vcEndVertex", "(" + vcDesc + ")V", false);
            registerMethod(vcOwner, "vertex", "(Lorg/joml/Matrix4f;FFF)" + vcDesc,
                    Opcodes.INVOKESTATIC, cs46, "vcVertex", "(" + vcDesc + "Lorg/joml/Matrix4f;FFF)" + vcDesc, false);
            registerMethod(vcOwner, "addVertex", "(Lorg/joml/Matrix4f;FFF)" + vcDesc,
                    Opcodes.INVOKESTATIC, cs46, "vcVertex", "(" + vcDesc + "Lorg/joml/Matrix4f;FFF)" + vcDesc, false);
            registerMethod(vcOwner, "vertex", "(DDD)" + vcDesc,
                    Opcodes.INVOKESTATIC, cs46, "vcVertex", "(" + vcDesc + "DDD)" + vcDesc, false);
            registerMethod(vcOwner, "vertex", "(FFFFFFFFFIIFFF)V",
                    Opcodes.INVOKESTATIC, cs46, "vcVertexFull", "(" + vcDesc + "FFFFFFFFFIIFFF)V", false);
            registerMethod(vcOwner, "color", "(IIII)" + vcDesc,
                    Opcodes.INVOKESTATIC, cs46, "vcColor", "(" + vcDesc + "IIII)" + vcDesc, false);
            registerMethod(vcOwner, "color", "(FFFF)" + vcDesc,
                    Opcodes.INVOKESTATIC, cs46, "vcColor", "(" + vcDesc + "FFFF)" + vcDesc, false);
            registerMethod(vcOwner, "uv", "(FF)" + vcDesc,
                    Opcodes.INVOKESTATIC, cs46, "vcUv", "(" + vcDesc + "FF)" + vcDesc, false);
            registerMethod(vcOwner, "uv2", "(I)" + vcDesc,
                    Opcodes.INVOKESTATIC, cs46, "vcUv2", "(" + vcDesc + "I)" + vcDesc, false);
            registerMethod(vcOwner, "uv2", "(II)" + vcDesc,
                    Opcodes.INVOKESTATIC, cs46, "vcUv2", "(" + vcDesc + "II)" + vcDesc, false);
            registerMethod(vcOwner, "overlayCoords", "(I)" + vcDesc,
                    Opcodes.INVOKESTATIC, cs46, "vcOverlayCoords", "(" + vcDesc + "I)" + vcDesc, false);
            registerMethod(vcOwner, "overlayCoords", "(II)" + vcDesc,
                    Opcodes.INVOKESTATIC, cs46, "vcOverlayCoords", "(" + vcDesc + "II)" + vcDesc, false);
            registerMethod(vcOwner, "normal", "(FFF)" + vcDesc,
                    Opcodes.INVOKESTATIC, cs46, "vcNormal", "(" + vcDesc + "FFF)" + vcDesc, false);
            registerMethod(vcOwner, "normal", "(Lorg/joml/Matrix3f;FFF)" + vcDesc,
                    Opcodes.INVOKESTATIC, cs46, "vcNormal", "(" + vcDesc + "Lorg/joml/Matrix3f;FFF)" + vcDesc, false);
            registerMethod(vcOwner, "defaultColor", "(IIII)V",
                    Opcodes.INVOKESTATIC, cs46, "vcDefaultColor", "(" + vcDesc + "IIII)V", false);
            registerMethod(vcOwner, "unsetDefaultColor", "()V",
                    Opcodes.INVOKESTATIC, cs46, "vcUnsetDefaultColor", "(" + vcDesc + ")V", false);
        }
        registerMethod("com/mojang/blaze3d/systems/RenderSystem", "enableBlend", "()V",
                Opcodes.INVOKESTATIC, cs46, "rsEnableBlend", "()V", false);
        registerMethod("com/mojang/blaze3d/systems/RenderSystem", "disableBlend", "()V",
                Opcodes.INVOKESTATIC, cs46, "rsDisableBlend", "()V", false);
        registerMethod("com/mojang/blaze3d/systems/RenderSystem", "setShader", "(Ljava/util/function/Supplier;)V",
                Opcodes.INVOKESTATIC, cs46, "rsSetShader", "(Ljava/util/function/Supplier;)V", false);
        registerMethod("com/mojang/blaze3d/systems/RenderSystem", "setShaderColor", "(FFFF)V",
                Opcodes.INVOKESTATIC, cs46, "rsSetShaderColor", "(FFFF)V", false);
        registerMethod("com/mojang/blaze3d/systems/RenderSystem", "setShaderTexture", "(ILnet/minecraft/resources/Identifier;)V",
                Opcodes.INVOKESTATIC, cs46, "rsSetShaderTexture", "(ILnet/minecraft/resources/Identifier;)V", false);

        // v47: Hierarchy-resolved Entity / LivingEntity / Mob / TamableAnimal / BlockEntity / Item / Worldgen / Client base redirects
        String entCls = "net/minecraft/world/entity/Entity";
        String livCls = "net/minecraft/world/entity/LivingEntity";
        String mobCls = "net/minecraft/world/entity/Mob";
        String tamCls = "net/minecraft/world/entity/TamableAnimal";
        String aniCls = "net/minecraft/world/entity/animal/Animal";
        String arrCls = "net/minecraft/world/entity/projectile/arrow/AbstractArrow";
        String ta47 = "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems";

        registerMethod(entCls, "isInWaterOrBubble", "()Z", Opcodes.INVOKEVIRTUAL, entCls, "isInWater", "()Z", false);
        registerMethod(entCls, "isInWaterRainOrBubble", "()Z", Opcodes.INVOKEVIRTUAL, entCls, "isInWaterOrRain", "()Z", false);
        registerMethod(entCls, "moveTo", "(DDDFF)V", Opcodes.INVOKEVIRTUAL, entCls, "snapTo", "(DDDFF)V", false);
        registerMethod(entCls, "moveTo", "(DDD)V", Opcodes.INVOKEVIRTUAL, entCls, "snapTo", "(DDD)V", false);
        registerMethod(entCls, "moveTo", "(Lnet/minecraft/world/phys/Vec3;)V", Opcodes.INVOKEVIRTUAL, entCls, "snapTo", "(Lnet/minecraft/world/phys/Vec3;)V", false);
        registerMethod(entCls, "moveTo", "(Lnet/minecraft/core/BlockPos;FF)V", Opcodes.INVOKEVIRTUAL, entCls, "snapTo", "(Lnet/minecraft/core/BlockPos;FF)V", false);
        registerMethod(entCls, "absMoveTo", "(DDDFF)V", Opcodes.INVOKEVIRTUAL, entCls, "absSnapTo", "(DDDFF)V", false);
        registerMethod(entCls, "absMoveTo", "(DDD)V", Opcodes.INVOKEVIRTUAL, entCls, "absSnapTo", "(DDD)V", false);
        registerMethod(entCls, "setInvulnerable", "(Z)V", Opcodes.INVOKEVIRTUAL, entCls, "setPermanentlyInvulnerable", "(Z)V", false);
        registerMethod(entCls, "getStepHeight", "()F", Opcodes.INVOKEVIRTUAL, entCls, "maxUpStep", "()F", false);
        registerMethod(entCls, "getCommandSenderWorld", "()Lnet/minecraft/world/level/Level;", Opcodes.INVOKEVIRTUAL, entCls, "level", "()Lnet/minecraft/world/level/Level;", false);
        registerMethod(entCls, "getBoundingBoxForCulling", "()Lnet/minecraft/world/phys/AABB;", Opcodes.INVOKEVIRTUAL, entCls, "getBoundingBox", "()Lnet/minecraft/world/phys/AABB;", false);
        registerMethod(entCls, "getNameTagOffsetY", "()F", Opcodes.INVOKEVIRTUAL, entCls, "getBbHeight", "()F", false);
        registerMethod(entCls, "getFeetBlockState", "()Lnet/minecraft/world/level/block/state/BlockState;", Opcodes.INVOKEVIRTUAL, entCls, "getInBlockState", "()Lnet/minecraft/world/level/block/state/BlockState;", false);
        registerMethod(entCls, "spawnAtLocation", "(Lnet/minecraft/world/item/ItemStack;F)Lnet/minecraft/world/entity/item/ItemEntity;",
                Opcodes.INVOKESTATIC, eb46, "spawnAtLocation", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/item/ItemStack;F)Lnet/minecraft/world/entity/item/ItemEntity;", false);
        registerMethod(entCls, "spawnAtLocation", "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/entity/item/ItemEntity;",
                Opcodes.INVOKESTATIC, eb46, "spawnAtLocation", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/entity/item/ItemEntity;", false);
        registerMethod(entCls, "spawnAtLocation", "(Lnet/minecraft/world/level/ItemLike;)Lnet/minecraft/world/entity/item/ItemEntity;",
                Opcodes.INVOKESTATIC, eb46, "spawnAtLocation", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/ItemLike;)Lnet/minecraft/world/entity/item/ItemEntity;", false);
        registerMethod(entCls, "spawnAtLocation", "(Lnet/minecraft/world/level/ItemLike;I)Lnet/minecraft/world/entity/item/ItemEntity;",
                Opcodes.INVOKESTATIC, eb46, "spawnAtLocation", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/ItemLike;I)Lnet/minecraft/world/entity/item/ItemEntity;", false);
        registerMethod(entCls, "setMaxUpStep", "(F)V", Opcodes.INVOKESTATIC, eb46, "setMaxUpStep", "(Lnet/minecraft/world/entity/Entity;F)V", false);
        registerMethod(entCls, "onAddedToLevel", "()V", Opcodes.INVOKESTATIC, eb46, "noopEntityMethod", "(Lnet/minecraft/world/entity/Entity;)V", false);
        registerMethod(entCls, "checkInsideBlocks", "()V", Opcodes.INVOKESTATIC, eb46, "noopEntityMethod", "(Lnet/minecraft/world/entity/Entity;)V", false);
        registerMethod(entCls, "invalidateCaps", "()V", Opcodes.INVOKESTATIC, eb46, "noopEntityMethod", "(Lnet/minecraft/world/entity/Entity;)V", false);
        registerMethod(entCls, "isInvulnerableTo", "(Lnet/minecraft/world/damagesource/DamageSource;)Z",
                Opcodes.INVOKESTATIC, eb46, "isInvulnerableToEntity", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;)Z", false);
        registerMethod(entCls, "startRiding", "(Lnet/minecraft/world/entity/Entity;Z)Z",
                Opcodes.INVOKESTATIC, eb46, "startRidingEntity", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;Z)Z", false);
        registerMethod(entCls, "newDoubleList", "([D)Lnet/minecraft/nbt/ListTag;",
                Opcodes.INVOKESTATIC, eb46, "createDoubleList", "(Lnet/minecraft/world/entity/Entity;[D)Lnet/minecraft/nbt/ListTag;", false);
        registerMethod(entCls, "getServer", "()Lnet/minecraft/server/MinecraftServer;",
                Opcodes.INVOKESTATIC, eb46, "getEntityServer", "(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/server/MinecraftServer;", false);
        registerMethod(entCls, "kill", "()V", Opcodes.INVOKESTATIC, eb46, "killEntity", "(Lnet/minecraft/world/entity/Entity;)V", false);
        registerMethod(entCls, "isAddedToWorld", "()Z", Opcodes.INVOKESTATIC, eb46, "isAddedToLevel", "(Lnet/minecraft/world/entity/Entity;)Z", false);
        registerMethod(entCls, "isControlledByLocalInstance", "()Z", Opcodes.INVOKESTATIC, eb46, "isControlledByLocalInstance", "(Lnet/minecraft/world/entity/Entity;)Z", false);
        registerMethod(entCls, "captureDrops", "()Ljava/util/Collection;",
                Opcodes.INVOKESTATIC, eb46, "captureDrops", "(Lnet/minecraft/world/entity/Entity;)Ljava/util/Collection;", false);
        registerMethod(entCls, "captureDrops", "(Ljava/util/Collection;)Ljava/util/Collection;",
                Opcodes.INVOKESTATIC, eb46, "captureDrops", "(Lnet/minecraft/world/entity/Entity;Ljava/util/Collection;)Ljava/util/Collection;", false);
        registerMethod(entCls, "isInFluidType", "()Z", Opcodes.INVOKEVIRTUAL, entCls, "isInWater", "()Z", false);
        registerMethod(entCls, "isInFluidType", "(Lnet/minecraft/world/level/material/FluidState;)Z",
                Opcodes.INVOKESTATIC, eb46, "isInFluidType", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/material/FluidState;)Z", false);
        registerMethod(entCls, "isInFluidType", "(Ljava/util/function/BiPredicate;)Z",
                Opcodes.INVOKESTATIC, eb46, "isInFluidType", "(Lnet/minecraft/world/entity/Entity;Ljava/util/function/BiPredicate;)Z", false);
        registerMethod(entCls, "getFluidTypeHeight", "(L" + cr + "$FluidType;)D",
                Opcodes.INVOKESTATIC, eb46, "getFluidTypeHeight", "(Lnet/minecraft/world/entity/Entity;L" + cr + "$FluidType;)D", false);
        registerMethod(entCls, "canFluidExtinguish", "(L" + cr + "$FluidType;)Z",
                Opcodes.INVOKESTATIC, eb46, "canFluidExtinguish", "(Lnet/minecraft/world/entity/Entity;L" + cr + "$FluidType;)Z", false);
        registerMethod(entCls, "isPushedByFluid", "(L" + cr + "$FluidType;)Z",
                Opcodes.INVOKESTATIC, eb46, "isPushedByFluid", "(Lnet/minecraft/world/entity/Entity;L" + cr + "$FluidType;)Z", false);
        registerMethod(entCls, "moveInFluid", "(Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/phys/Vec3;D)Z",
                Opcodes.INVOKESTATIC, eb46, "moveInFluid", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/phys/Vec3;D)Z", false);
        registerMethod(entCls, "doEnchantDamageEffects", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/Entity;)V",
                Opcodes.INVOKESTATIC, eb46, "doEnchantDamageEffects", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/Entity;)V", false);
        registerMethod(entCls, "causeFallDamage", "(FFLnet/minecraft/world/damagesource/DamageSource;)Z",
                Opcodes.INVOKESTATIC, eb46, "causeFallDamage", "(Lnet/minecraft/world/entity/Entity;FFLnet/minecraft/world/damagesource/DamageSource;)Z", false);
        registerMethod(entCls, "save", "(Lnet/minecraft/nbt/CompoundTag;)Z",
                Opcodes.INVOKESTATIC, eb46, "saveEntity", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/nbt/CompoundTag;)Z", false);
        registerMethod(entCls, "saveAsPassenger", "(Lnet/minecraft/nbt/CompoundTag;)Z",
                Opcodes.INVOKESTATIC, eb46, "saveEntity", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/nbt/CompoundTag;)Z", false);
        registerMethod(entCls, "saveWithoutId", "(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/nbt/CompoundTag;",
                Opcodes.INVOKESTATIC, eb46, "saveWithoutId", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/nbt/CompoundTag;", false);
        registerMethod(entCls, "load", "(Lnet/minecraft/nbt/CompoundTag;)V",
                Opcodes.INVOKESTATIC, eb46, "noopSaveData", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/nbt/CompoundTag;)V", false);
        registerMethod(entCls, "serializeNBT", "(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;",
                Opcodes.INVOKESTATIC, eb46, "serializeEntityNbt", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;", false);
        registerMethod(entCls, "deserializeNBT", "(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/CompoundTag;)V",
                Opcodes.INVOKESTATIC, eb46, "deserializeEntityNbt", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/CompoundTag;)V", false);
        registerMethod(entCls, "getPassengersRidingOffset", "()D",
                Opcodes.INVOKESTATIC, eb46, "getPassengersRidingOffset", "(Lnet/minecraft/world/entity/Entity;)D", false);
        registerMethod(entCls, "sendPairingData", "(Lnet/minecraft/server/level/ServerPlayer;Ljava/util/function/Consumer;)V",
                Opcodes.INVOKESTATIC, eb46, "sendPairingData", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/server/level/ServerPlayer;Ljava/util/function/Consumer;)V", false);
        registerMethod(entCls, "getCapability", "(L" + cr + "$Capability;Lnet/minecraft/core/Direction;)L" + cr + "$LazyOptional;",
                Opcodes.INVOKESTATIC, cr, "getCapability", "(Ljava/lang/Object;L" + cr + "$Capability;Lnet/minecraft/core/Direction;)L" + cr + "$LazyOptional;", false);
        registerMethod(entCls, "getCapability", "(L" + cr + "$Capability;)L" + cr + "$LazyOptional;",
                Opcodes.INVOKESTATIC, cr, "getCapability", "(Ljava/lang/Object;L" + cr + "$Capability;)L" + cr + "$LazyOptional;", false);

        registerMethod(livCls, "updateSwingTime", "()V",
                Opcodes.INVOKESTATIC, eb46, "updateSwingTime", "(Lnet/minecraft/world/entity/LivingEntity;)V", false);
        registerMethod(livCls, "getAttribute", "(Lnet/minecraft/world/entity/ai/attributes/Attribute;)Lnet/minecraft/world/entity/ai/attributes/AttributeInstance;",
                Opcodes.INVOKESTATIC, eb46, "getAttribute", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/ai/attributes/Attribute;)Lnet/minecraft/world/entity/ai/attributes/AttributeInstance;", false);
        registerMethod(livCls, "getAttributeValue", "(Lnet/minecraft/world/entity/ai/attributes/Attribute;)D",
                Opcodes.INVOKESTATIC, eb46, "getAttributeValue", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/ai/attributes/Attribute;)D", false);
        registerMethod(livCls, "getAttributeBaseValue", "(Lnet/minecraft/world/entity/ai/attributes/Attribute;)D",
                Opcodes.INVOKESTATIC, eb46, "getAttributeBaseValue", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/ai/attributes/Attribute;)D", false);
        registerMethod(livCls, "swing", "(Lnet/minecraft/world/InteractionHand;)V",
                Opcodes.INVOKESTATIC, eb46, "swingEntity", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/InteractionHand;)V", false);
        registerMethod(livCls, "swing", "(Lnet/minecraft/world/InteractionHand;Z)V",
                Opcodes.INVOKESTATIC, eb46, "swingEntity", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/InteractionHand;Z)V", false);
        registerMethod(livCls, "hasEffect", "(Lnet/minecraft/world/effect/MobEffect;)Z",
                Opcodes.INVOKESTATIC, eb46, "hasEffect", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/effect/MobEffect;)Z", false);
        registerMethod(livCls, "removeEffect", "(Lnet/minecraft/world/effect/MobEffect;)Z",
                Opcodes.INVOKESTATIC, eb46, "removeEffect", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/effect/MobEffect;)Z", false);
        registerMethod(livCls, "getEffect", "(Lnet/minecraft/world/effect/MobEffect;)Lnet/minecraft/world/effect/MobEffectInstance;",
                Opcodes.INVOKESTATIC, eb46, "getEffect", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/effect/MobEffect;)Lnet/minecraft/world/effect/MobEffectInstance;", false);
        registerMethod(livCls, "doHurtTarget", "(Lnet/minecraft/world/entity/Entity;)Z",
                Opcodes.INVOKESTATIC, eb46, "doHurtTarget", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/Entity;)Z", false);
        registerMethod(livCls, "calculateFallDamage", "(FF)I",
                Opcodes.INVOKESTATIC, eb46, "calculateFallDamage", "(Lnet/minecraft/world/entity/LivingEntity;FF)I", false);
        registerMethod(livCls, "randomTeleport", "(DDDZ)Z",
                Opcodes.INVOKESTATIC, eb46, "randomTeleport", "(Lnet/minecraft/world/entity/LivingEntity;DDDZ)Z", false);
        registerMethod(livCls, "getAttackAnim", "(F)F",
                Opcodes.INVOKEVIRTUAL, livCls, "getSwingAnimation", "(F)F", false);
        registerMethod(livCls, "broadcastBreakEvent", "(Lnet/minecraft/world/entity/EquipmentSlot;)V",
                Opcodes.INVOKESTATIC, eb46, "broadcastBreakEvent", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)V", false);
        registerMethod(livCls, "broadcastBreakEvent", "(Lnet/minecraft/world/InteractionHand;)V",
                Opcodes.INVOKESTATIC, eb46, "broadcastBreakEvent", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/InteractionHand;)V", false);
        registerMethod(livCls, "killedEntity", "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;)Z",
                Opcodes.INVOKESTATIC, eb46, "killedEntity", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;)Z", false);
        registerMethod(livCls, "dropCustomDeathLoot", "(Lnet/minecraft/world/damagesource/DamageSource;IZ)V",
                Opcodes.INVOKESTATIC, eb46, "dropCustomDeathLoot", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;IZ)V", false);
        registerMethod(livCls, "dropAllDeathLoot", "(Lnet/minecraft/world/damagesource/DamageSource;)V",
                Opcodes.INVOKESTATIC, eb46, "dropAllDeathLoot", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;)V", false);
        registerMethod(livCls, "dropFromLootTable", "(Lnet/minecraft/world/damagesource/DamageSource;Z)V",
                Opcodes.INVOKESTATIC, eb46, "dropFromLootTable", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;Z)V", false);
        registerMethod(livCls, "dropEquipment", "()V", Opcodes.INVOKESTATIC, eb46, "noopEntityMethod", "(Lnet/minecraft/world/entity/Entity;)V", false);
        registerMethod(livCls, "dropExperience", "()V", Opcodes.INVOKESTATIC, eb46, "noopEntityMethod", "(Lnet/minecraft/world/entity/Entity;)V", false);
        registerMethod(livCls, "shouldDropLoot", "()Z", Opcodes.INVOKEVIRTUAL, livCls, "shouldDropExperience", "()Z", false);
        registerMethod(livCls, "getExperienceReward", "()I",
                Opcodes.INVOKESTATIC, eb46, "getExperienceReward", "(Lnet/minecraft/world/entity/LivingEntity;)I", false);
        registerMethod(livCls, "getMobType", "()L" + wgNet + "$MobType;",
                Opcodes.INVOKESTATIC, wgNet, "getMobType", "(Lnet/minecraft/world/entity/LivingEntity;)L" + wgNet + "$MobType;", false);
        registerMethod(livCls, "onSoulSpeedBlock", "()Z",
                Opcodes.INVOKESTATIC, eb46, "onSoulSpeedBlock", "(Lnet/minecraft/world/entity/LivingEntity;)Z", false);
        registerMethod(livCls, "removeSoulSpeed", "()V",
                Opcodes.INVOKESTATIC, eb46, "removeSoulSpeed", "(Lnet/minecraft/world/entity/LivingEntity;)V", false);
        registerMethod(livCls, "shouldRemoveSoulSpeed", "(Lnet/minecraft/world/level/block/state/BlockState;)Z",
                Opcodes.INVOKESTATIC, eb46, "shouldRemoveSoulSpeed", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/block/state/BlockState;)Z", false);
        registerMethod(livCls, "tryAddSoulSpeed", "()V",
                Opcodes.INVOKESTATIC, eb46, "tryAddSoulSpeed", "(Lnet/minecraft/world/entity/LivingEntity;)V", false);
        registerMethod(livCls, "causeExtraKnockback", "(Lnet/minecraft/world/entity/Entity;FLnet/minecraft/world/phys/Vec3;)V",
                Opcodes.INVOKESTATIC, eb46, "causeExtraKnockback", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/Entity;FLnet/minecraft/world/phys/Vec3;)V", false);
        for (String eatOwner : new String[]{
                livCls,
                "net/minecraft/world/entity/player/Player",
                "net/minecraft/server/level/ServerPlayer",
                "net/minecraft/client/player/AbstractClientPlayer",
                "net/minecraft/client/player/LocalPlayer",
                mobCls,
                "net/minecraft/world/entity/PathfinderMob"
        }) {
            registerMethod(eatOwner, "eat",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;",
                    Opcodes.INVOKESTATIC, eb46, "livingEntityEat",
                    "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;", false);
            registerMethod(eatOwner, "eat",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/food/FoodProperties;)Lnet/minecraft/world/item/ItemStack;",
                    Opcodes.INVOKESTATIC, eb46, "livingEntityEat",
                    "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/food/FoodProperties;)Lnet/minecraft/world/item/ItemStack;", false);
        }

        registerMethod(mobCls, "getRestrictCenter", "()Lnet/minecraft/core/BlockPos;",
                Opcodes.INVOKEVIRTUAL, mobCls, "getHomePosition", "()Lnet/minecraft/core/BlockPos;", false);
        registerMethod(mobCls, "restrictTo", "(Lnet/minecraft/core/BlockPos;I)V",
                Opcodes.INVOKEVIRTUAL, mobCls, "setHomeTo", "(Lnet/minecraft/core/BlockPos;I)V", false);
        registerMethod(mobCls, "getRestrictRadius", "()F",
                Opcodes.INVOKESTATIC, eb46, "getRestrictRadius", "(Lnet/minecraft/world/entity/Mob;)F", false);
        registerMethod(mobCls, "hasRestriction", "()Z",
                Opcodes.INVOKEVIRTUAL, mobCls, "hasHome", "()Z", false);
        registerMethod(mobCls, "isWithinRestriction", "(Lnet/minecraft/core/BlockPos;)Z",
                Opcodes.INVOKEVIRTUAL, mobCls, "isWithinHome", "(Lnet/minecraft/core/BlockPos;)Z", false);
        registerMethod(mobCls, "isWithinRestriction", "()Z",
                Opcodes.INVOKEVIRTUAL, mobCls, "isWithinHome", "()Z", false);
        registerMethod(mobCls, "clearRestriction", "()V",
                Opcodes.INVOKEVIRTUAL, mobCls, "clearHome", "()V", false);
        registerMethod(mobCls, "dropLeash", "(ZZ)V",
                Opcodes.INVOKESTATIC, eb46, "dropLeash", "(Lnet/minecraft/world/entity/Mob;ZZ)V", false);
        registerMethod(mobCls, "restoreLeashFromSave", "()V",
                Opcodes.INVOKESTATIC, eb46, "noopEntityMethod", "(Lnet/minecraft/world/entity/Entity;)V", false);
        registerMethod(mobCls, "onLeashDistance", "(F)V",
                Opcodes.INVOKESTATIC, eb46, "noopLeashDistance", "(Lnet/minecraft/world/entity/Entity;F)V", false);
        registerMethod(mobCls, "customServerAiStep", "()V",
                Opcodes.INVOKESTATIC, eb46, "customServerAiStep", "(Lnet/minecraft/world/entity/Mob;)V", false);
        registerMethod(mobCls, "finalizeSpawn",
                "(Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/world/DifficultyInstance;Lnet/minecraft/world/entity/EntitySpawnReason;Lnet/minecraft/world/entity/SpawnGroupData;Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/entity/SpawnGroupData;",
                Opcodes.INVOKESTATIC, eb46, "finalizeSpawn",
                "(Lnet/minecraft/world/entity/Mob;Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/world/DifficultyInstance;Lnet/minecraft/world/entity/EntitySpawnReason;Lnet/minecraft/world/entity/SpawnGroupData;Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/entity/SpawnGroupData;", false);
        registerMethod(mobCls, "shouldDespawnInPeaceful", "()Z",
                Opcodes.INVOKESTATIC, eb46, "shouldDespawnInPeaceful", "(Lnet/minecraft/world/entity/Mob;)Z", false);
        registerMethod(mobCls, "convertTo", "(Lnet/minecraft/world/entity/EntityType;Z)Lnet/minecraft/world/entity/Mob;",
                Opcodes.INVOKESTATIC, eb46, "convertMobTo", "(Lnet/minecraft/world/entity/Mob;Lnet/minecraft/world/entity/EntityType;Z)Lnet/minecraft/world/entity/Mob;", false);
        registerMethod(mobCls, "populateDefaultEquipmentEnchantments", "(Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/DifficultyInstance;)V",
                Opcodes.INVOKESTATIC, eb46, "populateDefaultEquipmentEnchantments", "(Lnet/minecraft/world/entity/Mob;Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/DifficultyInstance;)V", false);

        registerMethod(tamCls, "getOwnerUUID", "()Ljava/util/UUID;",
                Opcodes.INVOKESTATIC, eb46, "getOwnerUUID", "(Lnet/minecraft/world/entity/TamableAnimal;)Ljava/util/UUID;", false);
        registerMethod(tamCls, "setOwnerUUID", "(Ljava/util/UUID;)V",
                Opcodes.INVOKESTATIC, eb46, "setOwnerUUID", "(Lnet/minecraft/world/entity/TamableAnimal;Ljava/util/UUID;)V", false);
        registerMethod(tamCls, "setTame", "(Z)V",
                Opcodes.INVOKESTATIC, eb46, "setTame", "(Lnet/minecraft/world/entity/TamableAnimal;Z)V", false);
        registerMethod(aniCls, "isBrightEnoughToSpawn", "(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;)Z",
                Opcodes.INVOKESTATIC, eb46, "isBrightEnoughToSpawn", "(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;)Z", false);

        registerMethod(arrCls, "getKnockback", "()I",
                Opcodes.INVOKESTATIC, eb46, "getArrowKnockback", "(Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;)I", false);
        registerMethod(arrCls, "shotFromCrossbow", "()Z",
                Opcodes.INVOKESTATIC, eb46, "isArrowShotFromCrossbow", "(Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;)Z", false);
        registerMethod(arrCls, "getBaseDamage", "()D",
                Opcodes.INVOKESTATIC, eb46, "getArrowBaseDamage", "(Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;)D", false);

        String beCls = "net/minecraft/world/level/block/entity/BlockEntity";
        registerMethod(beCls, "saveWithId", "()Lnet/minecraft/nbt/CompoundTag;",
                Opcodes.INVOKESTATIC, vt46, "saveBlockEntityWithId", "(Lnet/minecraft/world/level/block/entity/BlockEntity;)Lnet/minecraft/nbt/CompoundTag;", false);
        registerMethod(beCls, "saveWithoutMetadata", "()Lnet/minecraft/nbt/CompoundTag;",
                Opcodes.INVOKESTATIC, vt46, "saveBlockEntityWithoutMetadata", "(Lnet/minecraft/world/level/block/entity/BlockEntity;)Lnet/minecraft/nbt/CompoundTag;", false);
        registerMethod(beCls, "handleUpdateTag", "(Lnet/minecraft/nbt/CompoundTag;)V",
                Opcodes.INVOKESTATIC, vt46, "handleBlockEntityUpdateTag", "(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/nbt/CompoundTag;)V", false);
        registerMethod(beCls, "handleUpdateTag", "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
                Opcodes.INVOKESTATIC, vt46, "handleBlockEntityUpdateTag", "(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V", false);
        registerMethod(beCls, "requestModelDataUpdate", "()V",
                Opcodes.INVOKESTATIC, vt46, "requestBlockEntityModelDataUpdate", "(Lnet/minecraft/world/level/block/entity/BlockEntity;)V", false);
        registerMethod(beCls, "getModelData", "()Lio/github/mcbridge/shim/forge/LegacyClientExtensionsAndGuiBridge$ModelData;",
                Opcodes.INVOKESTATIC, vt46, "getBlockEntityModelData", "(Lnet/minecraft/world/level/block/entity/BlockEntity;)Lio/github/mcbridge/shim/forge/LegacyClientExtensionsAndGuiBridge$ModelData;", false);
        registerMethod(beCls, "onLoad", "()V",
                Opcodes.INVOKESTATIC, vt46, "noopBlockEntity", "(Lnet/minecraft/world/level/block/entity/BlockEntity;)V", false);
        registerMethod(beCls, "onChunkUnloaded", "()V",
                Opcodes.INVOKESTATIC, vt46, "noopBlockEntity", "(Lnet/minecraft/world/level/block/entity/BlockEntity;)V", false);
        registerMethod(beCls, "hasCustomOutlineRendering", "(Lnet/minecraft/world/entity/player/Player;)Z",
                Opcodes.INVOKESTATIC, vt46, "hasCustomOutlineRendering", "(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/entity/player/Player;)Z", false);
        registerMethod(beCls, "loadAdditional", "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
                Opcodes.INVOKESTATIC, vt46, "noopBlockEntitySaveLoad", "(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V", false);
        registerMethod(beCls, "saveAdditional", "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
                Opcodes.INVOKESTATIC, vt46, "noopBlockEntitySaveLoad", "(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V", false);
        registerMethod(beCls, "onDataPacket", "(Lnet/minecraft/network/Connection;Lnet/minecraft/network/protocol/game/ClientboundBlockEntityDataPacket;Lnet/minecraft/core/HolderLookup$Provider;)V",
                Opcodes.INVOKESTATIC, vt46, "noopBlockEntityDataPacket", "(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/network/Connection;Lnet/minecraft/network/protocol/game/ClientboundBlockEntityDataPacket;Lnet/minecraft/core/HolderLookup$Provider;)V", false);
        registerMethod(beCls, "getCapability", "(L" + cr + "$Capability;Lnet/minecraft/core/Direction;)L" + cr + "$LazyOptional;",
                Opcodes.INVOKESTATIC, cr, "getCapability", "(Ljava/lang/Object;L" + cr + "$Capability;Lnet/minecraft/core/Direction;)L" + cr + "$LazyOptional;", false);
        registerMethod(beCls, "getCapability", "(L" + cr + "$Capability;)L" + cr + "$LazyOptional;",
                Opcodes.INVOKESTATIC, cr, "getCapability", "(Ljava/lang/Object;L" + cr + "$Capability;)L" + cr + "$LazyOptional;", false);

        String itmCls = "net/minecraft/world/item/Item";
        registerMethod(itmCls, "getXpRepairRatio", "(Lnet/minecraft/world/item/ItemStack;)F",
                Opcodes.INVOKESTATIC, ta47, "getXpRepairRatio", "(Lnet/minecraft/world/item/Item;Lnet/minecraft/world/item/ItemStack;)F", false);
        registerMethod(itmCls, "canEquip", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/world/entity/LivingEntity;)Z",
                Opcodes.INVOKESTATIC, ta47, "canEquipItem", "(Lnet/minecraft/world/item/Item;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/world/entity/LivingEntity;)Z", false);
        registerMethod(itmCls, "supportsEnchantment", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Holder;)Z",
                Opcodes.INVOKESTATIC, ta47, "supportsEnchantment", "(Lnet/minecraft/world/item/Item;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Holder;)Z", false);
        registerMethod(itmCls, "getRarity", "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/Rarity;",
                Opcodes.INVOKESTATIC, ta47, "getItemRarity", "(Lnet/minecraft/world/item/Item;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/Rarity;", false);
        registerMethod(itmCls, "getDescription", "()Lnet/minecraft/network/chat/Component;",
                Opcodes.INVOKESTATIC, ta47, "getItemDescription", "(Lnet/minecraft/world/item/Item;)Lnet/minecraft/network/chat/Component;", false);
        registerMethod(itmCls, "getOrCreateDescriptionId", "()Ljava/lang/String;",
                Opcodes.INVOKESTATIC, ta47, "getOrCreateDescriptionId", "(Lnet/minecraft/world/item/Item;)Ljava/lang/String;", false);
        registerMethod(itmCls, "hasCustomColor", "(Lnet/minecraft/world/item/ItemStack;)Z",
                Opcodes.INVOKESTATIC, ta47, "hasCustomColor", "(Lnet/minecraft/world/item/Item;Lnet/minecraft/world/item/ItemStack;)Z", false);
        registerMethod(itmCls, "customArrow", "(Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;",
                Opcodes.INVOKESTATIC, ta47, "customArrow", "(Lnet/minecraft/world/item/Item;Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;", false);
        registerMethod(itmCls, "use", "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)L" + vt46 + "$InteractionResultHolder;",
                Opcodes.INVOKESTATIC, vt46, "useItemLegacy", "(Lnet/minecraft/world/item/Item;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)L" + vt46 + "$InteractionResultHolder;", false);
        registerMethod("net/minecraft/world/item/BlockItem", "getBlockEntityData", "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/nbt/CompoundTag;",
                Opcodes.INVOKESTATIC, ta47, "getBlockEntityData", "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/nbt/CompoundTag;", false);
        registerMethod(ta47 + "$LegacyArmorItem", "getMaterial", "()L" + ta47 + "$LegacyArmorMaterialInterface;",
                Opcodes.INVOKESTATIC, ta47, "getLegacyInterfaceMaterial", "(L" + ta47 + "$LegacyArmorItem;)L" + ta47 + "$LegacyArmorMaterialInterface;", false);
        registerMethod("net/minecraft/world/inventory/ItemCombinerMenu", "getInputSlots", "()Lnet/minecraft/world/Container;",
                Opcodes.INVOKESTATIC, vt46, "getInputSlots", "(Lnet/minecraft/world/inventory/ItemCombinerMenu;)Lnet/minecraft/world/Container;", false);
        registerMethod(vt46 + "$WeightedEntryIntrusiveBase", "getWeight", "()L" + wgNet + "$Weight;",
                Opcodes.INVOKESTATIC, vt46, "getWeightedEntryWeight", "(L" + vt46 + "$WeightedEntryIntrusiveBase;)L" + wgNet + "$Weight;", false);

        registerMethod("net/minecraft/data/tags/EntityTypeTagsProvider", "tag", "(Lnet/minecraft/tags/TagKey;)L" + wgNet + "$IntrinsicTagAppender;",
                Opcodes.INVOKESTATIC, wgNet, "tagAppenderFor", "(Ljava/lang/Object;Lnet/minecraft/tags/TagKey;)L" + wgNet + "$IntrinsicTagAppender;", false);
        registerMethod("net/minecraft/data/tags/BiomeTagsProvider", "tag", "(Lnet/minecraft/tags/TagKey;)L" + wgNet + "$TagAppender;",
                Opcodes.INVOKESTATIC, wgNet, "tagAppenderForBiome", "(Ljava/lang/Object;Lnet/minecraft/tags/TagKey;)L" + wgNet + "$TagAppender;", false);
        registerMethod("net/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer", "tryPlaceLeaf",
                "(Lnet/minecraft/world/level/LevelSimulatedReader;Lnet/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer$FoliageSetter;Lnet/minecraft/util/RandomSource;L" + wgNet + "$TreeConfiguration;Lnet/minecraft/core/BlockPos;)Z",
                Opcodes.INVOKESTATIC, wgNet, "tryPlaceLeaf",
                "(Lnet/minecraft/world/level/LevelSimulatedReader;Lnet/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer$FoliageSetter;Lnet/minecraft/util/RandomSource;L" + wgNet + "$TreeConfiguration;Lnet/minecraft/core/BlockPos;)Z", false);
        registerMethod("net/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer", "placeLeavesRow",
                "(Lnet/minecraft/world/level/LevelSimulatedReader;Lnet/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer$FoliageSetter;Lnet/minecraft/util/RandomSource;L" + wgNet + "$TreeConfiguration;Lnet/minecraft/core/BlockPos;IIZ)V",
                Opcodes.INVOKESTATIC, wgNet, "placeLeavesRow",
                "(Lnet/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer;Lnet/minecraft/world/level/LevelSimulatedReader;Lnet/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer$FoliageSetter;Lnet/minecraft/util/RandomSource;L" + wgNet + "$TreeConfiguration;Lnet/minecraft/core/BlockPos;IIZ)V", false);
        registerMethod("net/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer", "placeLog",
                "(Lnet/minecraft/world/level/LevelSimulatedReader;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;L" + wgNet + "$TreeConfiguration;)Z",
                Opcodes.INVOKESTATIC, wgNet, "placeLog",
                "(Lnet/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer;Lnet/minecraft/world/level/LevelSimulatedReader;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;L" + wgNet + "$TreeConfiguration;)Z", false);
        registerMethod("net/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer", "placeLog",
                "(Lnet/minecraft/world/level/WorldGenLevel;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;L" + wgNet + "$TreeConfiguration;)Z",
                Opcodes.INVOKESTATIC, wgNet, "placeLog",
                "(Lnet/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer;Lnet/minecraft/world/level/WorldGenLevel;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;L" + wgNet + "$TreeConfiguration;)Z", false);
        registerMethod("net/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer", "placeLog",
                "(Lnet/minecraft/world/level/LevelSimulatedReader;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;L" + wgNet + "$TreeConfiguration;Ljava/util/function/Function;)Z",
                Opcodes.INVOKESTATIC, wgNet, "placeLog",
                "(Lnet/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer;Lnet/minecraft/world/level/LevelSimulatedReader;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;L" + wgNet + "$TreeConfiguration;Ljava/util/function/Function;)Z", false);
        registerMethod("net/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer", "setDirtAt",
                "(Lnet/minecraft/world/level/LevelSimulatedReader;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;L" + wgNet + "$TreeConfiguration;)V",
                Opcodes.INVOKESTATIC, wgNet, "setDirtAt",
                "(Lnet/minecraft/world/level/LevelSimulatedReader;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;L" + wgNet + "$TreeConfiguration;)V", false);

        for (String rtOwner : new String[]{
                "net/minecraft/client/renderer/rendertype/RenderType",
                "net/minecraft/client/renderer/rendertype/RenderTypes",
                "net/minecraft/client/renderer/RenderType"
        }) {
            registerMethod(rtOwner, "create",
                    "(Ljava/lang/String;Lcom/mojang/renderpearl/api/vertex/VertexFormat;Lcom/mojang/renderpearl/api/pipeline/PrimitiveTopology;IZZL" + cs46 + "$CompositeState;)Lnet/minecraft/client/renderer/rendertype/RenderType;",
                    Opcodes.INVOKESTATIC, cs46 + "$RenderTypeHelper", "create",
                    "(Ljava/lang/String;Lcom/mojang/renderpearl/api/vertex/VertexFormat;Lcom/mojang/renderpearl/api/pipeline/PrimitiveTopology;IZZL" + cs46 + "$CompositeState;)Lnet/minecraft/client/renderer/rendertype/RenderType;", false);
            registerMethod(rtOwner, "create",
                    "(Ljava/lang/String;Lcom/mojang/renderpearl/api/vertex/VertexFormat;Lcom/mojang/renderpearl/api/pipeline/PrimitiveTopology;IL" + cs46 + "$CompositeState;)Lnet/minecraft/client/renderer/rendertype/RenderType;",
                    Opcodes.INVOKESTATIC, cs46 + "$RenderTypeHelper", "create",
                    "(Ljava/lang/String;Lcom/mojang/renderpearl/api/vertex/VertexFormat;Lcom/mojang/renderpearl/api/pipeline/PrimitiveTopology;IL" + cs46 + "$CompositeState;)Lnet/minecraft/client/renderer/rendertype/RenderType;", false);
            registerMethod(rtOwner, "bufferSize", "()I",
                    Opcodes.INVOKESTATIC, cs46 + "$RenderTypeHelper", "bufferSize",
                    "(Lnet/minecraft/client/renderer/rendertype/RenderType;)I", false);
            registerMethod(rtOwner, "endPortal", "()Lnet/minecraft/client/renderer/rendertype/RenderType;",
                    Opcodes.INVOKESTATIC, "net/minecraft/client/renderer/rendertype/RenderTypes", "endPortal",
                    "()Lnet/minecraft/client/renderer/rendertype/RenderType;", false);
            registerMethod(rtOwner, "entityGlintDirect", "()Lnet/minecraft/client/renderer/rendertype/RenderType;",
                    Opcodes.INVOKESTATIC, "net/minecraft/client/renderer/rendertype/RenderTypes", "patternedShieldGlint",
                    "()Lnet/minecraft/client/renderer/rendertype/RenderType;", false);
        }

        registerMethod("net/minecraft/client/model/Model", "renderToBuffer",
                "(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;II)V",
                Opcodes.INVOKESTATIC, cs46, "renderModelToBuffer",
                "(Lnet/minecraft/client/model/Model;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;II)V", false);
        registerMethod("net/minecraft/client/model/Model", "renderToBuffer",
                "(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V",
                Opcodes.INVOKESTATIC, cs46, "renderModelToBuffer",
                "(Lnet/minecraft/client/model/Model;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V", false);
        registerMethod("net/minecraft/client/model/EntityModel", "copyPropertiesTo",
                "(Lnet/minecraft/client/model/EntityModel;)V",
                Opcodes.INVOKESTATIC, cs46, "copyEntityModelProperties",
                "(Lnet/minecraft/client/model/EntityModel;Lnet/minecraft/client/model/EntityModel;)V", false);
        registerMethod("net/minecraft/client/renderer/entity/ArrowRenderer", "vertex",
                "(Lorg/joml/Matrix4f;Lorg/joml/Matrix3f;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIIFFIIII)V",
                Opcodes.INVOKESTATIC, cs46, "arrowVertex",
                "(Ljava/lang/Object;Lorg/joml/Matrix4f;Lorg/joml/Matrix3f;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIIFFIIII)V", false);

        registerMethod("net/minecraft/client/gui/screens/Screen", "renderBackground",
                "(L" + cs46 + "$GuiGraphics;)V",
                Opcodes.INVOKESTATIC, cs46, "renderScreenBackground",
                "(Lnet/minecraft/client/gui/screens/Screen;L" + cs46 + "$GuiGraphics;)V", false);
        registerMethod("net/minecraft/client/gui/screens/Screen", "renderTransparentBackground",
                "(L" + cs46 + "$GuiGraphics;)V",
                Opcodes.INVOKESTATIC, cs46, "renderScreenBackground",
                "(Lnet/minecraft/client/gui/screens/Screen;L" + cs46 + "$GuiGraphics;)V", false);
        registerMethod("net/minecraft/client/gui/screens/Screen", "getMinecraft",
                "()Lnet/minecraft/client/Minecraft;",
                Opcodes.INVOKESTATIC, cs46, "getScreenMinecraft",
                "(Lnet/minecraft/client/gui/screens/Screen;)Lnet/minecraft/client/Minecraft;", false);
        registerMethod("net/minecraft/client/gui/screens/Screen", "hasShiftDown", "()Z",
                Opcodes.INVOKESTATIC, cs46, "hasShiftDown", "()Z", false);
        registerMethod("net/minecraft/client/gui/screens/inventory/AbstractContainerScreen", "renderTooltip",
                "(L" + cs46 + "$GuiGraphics;II)V",
                Opcodes.INVOKESTATIC, cs46, "renderScreenTooltip",
                "(Lnet/minecraft/client/gui/screens/inventory/AbstractContainerScreen;L" + cs46 + "$GuiGraphics;II)V", false);
        registerMethod("net/minecraft/client/gui/screens/inventory/AbstractContainerScreen", "getLeftPos", "()I",
                Opcodes.INVOKESTATIC, cs46, "getScreenLeftPos",
                "(Lnet/minecraft/client/gui/screens/inventory/AbstractContainerScreen;)I", false);
        registerMethod("net/minecraft/client/gui/screens/inventory/AbstractContainerScreen", "getTopPos", "()I",
                Opcodes.INVOKESTATIC, cs46, "getScreenTopPos",
                "(Lnet/minecraft/client/gui/screens/inventory/AbstractContainerScreen;)I", false);

        String entRenCls = "net/minecraft/client/renderer/entity/EntityRenderer";
        String livRenCls = "net/minecraft/client/renderer/entity/LivingEntityRenderer";
        String mobRenCls = "net/minecraft/client/renderer/entity/MobRenderer";
        String renLayerCls = "net/minecraft/client/renderer/entity/layers/RenderLayer";
        String armorLayerCls = "net/minecraft/client/renderer/entity/layers/HumanoidArmorLayer";
        registerMethod(entRenCls, "getRenderOffset", "(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/world/phys/Vec3;",
                Opcodes.INVOKESTATIC, cs46, "getEntityRenderOffset", "(Ljava/lang/Object;Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/world/phys/Vec3;", false);
        registerMethod(entRenCls, "shouldRender", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z",
                Opcodes.INVOKESTATIC, cs46, "shouldRenderEntity", "(Ljava/lang/Object;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z", false);
        registerMethod(entRenCls, "getTextureLocation", "(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/resources/Identifier;",
                Opcodes.INVOKESTATIC, cs46, "getEntityTextureLocation", "(Ljava/lang/Object;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/resources/Identifier;", false);
        registerMethod(entRenCls, "render", "(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;I)V",
                Opcodes.INVOKESTATIC, cs46, "renderEntityLegacy", "(Ljava/lang/Object;Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;I)V", false);
        registerMethod(entRenCls, "renderNameTag", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/chat/Component;Lcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;I)V",
                Opcodes.INVOKESTATIC, cs46, "renderEntityNameTagLegacy", "(Ljava/lang/Object;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/chat/Component;Lcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;I)V", false);
        registerMethod(entRenCls, "shouldShowName", "(Lnet/minecraft/world/entity/Entity;)Z",
                Opcodes.INVOKESTATIC, cs46, "shouldShowEntityName", "(Ljava/lang/Object;Lnet/minecraft/world/entity/Entity;)Z", false);
        registerMethod(mobRenCls, "shouldShowName", "(Lnet/minecraft/world/entity/Mob;)Z",
                Opcodes.INVOKESTATIC, cs46, "shouldShowEntityName", "(Ljava/lang/Object;Lnet/minecraft/world/entity/Entity;)Z", false);
        registerMethod(livRenCls, "render", "(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;I)V",
                Opcodes.INVOKESTATIC, cs46, "renderEntityLegacy", "(Ljava/lang/Object;Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;I)V", false);
        registerMethod(mobRenCls, "render", "(Lnet/minecraft/world/entity/Mob;FFLcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;I)V",
                Opcodes.INVOKESTATIC, cs46, "renderEntityLegacy", "(Ljava/lang/Object;Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;I)V", false);
        registerMethod(livRenCls, "isShaking", "(Lnet/minecraft/world/entity/LivingEntity;)Z",
                Opcodes.INVOKESTATIC, cs46, "isEntityShaking", "(Ljava/lang/Object;Lnet/minecraft/world/entity/LivingEntity;)Z", false);
        registerMethod(livRenCls, "getFlipDegrees", "(Lnet/minecraft/world/entity/LivingEntity;)F",
                Opcodes.INVOKESTATIC, cs46, "getEntityFlipDegrees", "(Ljava/lang/Object;Lnet/minecraft/world/entity/LivingEntity;)F", false);
        registerMethod(livRenCls, "getWhiteOverlayProgress", "(Lnet/minecraft/world/entity/LivingEntity;F)F",
                Opcodes.INVOKESTATIC, cs46, "getEntityWhiteOverlayProgress", "(Ljava/lang/Object;Lnet/minecraft/world/entity/LivingEntity;F)F", false);
        registerMethod(livRenCls, "getOverlayCoords", "(Lnet/minecraft/world/entity/LivingEntity;F)I",
                Opcodes.INVOKESTATIC, cs46, "getEntityOverlayCoords", "(Lnet/minecraft/world/entity/LivingEntity;F)I", false);
        registerMethod(livRenCls, "getBob", "(Lnet/minecraft/world/entity/LivingEntity;F)F",
                Opcodes.INVOKESTATIC, cs46, "getEntityBob", "(Ljava/lang/Object;Lnet/minecraft/world/entity/LivingEntity;F)F", false);
        registerMethod(livRenCls, "getAttackAnim", "(Lnet/minecraft/world/entity/LivingEntity;F)F",
                Opcodes.INVOKESTATIC, cs46, "getEntityAttackAnim", "(Ljava/lang/Object;Lnet/minecraft/world/entity/LivingEntity;F)F", false);
        registerMethod(livRenCls, "isBodyVisible", "(Lnet/minecraft/world/entity/LivingEntity;)Z",
                Opcodes.INVOKESTATIC, cs46, "isEntityBodyVisible", "(Ljava/lang/Object;Lnet/minecraft/world/entity/LivingEntity;)Z", false);
        registerMethod(livRenCls, "setupRotations", "(Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/vertex/PoseStack;FFF)V",
                Opcodes.INVOKESTATIC, cs46, "setupEntityRotations", "(Ljava/lang/Object;Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/vertex/PoseStack;FFF)V", false);
        registerMethod(livRenCls, "setupRotations", "(Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V",
                Opcodes.INVOKESTATIC, cs46, "setupEntityRotations", "(Ljava/lang/Object;Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V", false);
        registerMethod(livRenCls, "scale", "(Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/vertex/PoseStack;F)V",
                Opcodes.INVOKESTATIC, cs46, "scaleEntityLegacy", "(Ljava/lang/Object;Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/vertex/PoseStack;F)V", false);
        registerMethod(livRenCls, "getRenderType", "(Lnet/minecraft/world/entity/LivingEntity;ZZZ)Lnet/minecraft/client/renderer/rendertype/RenderType;",
                Opcodes.INVOKESTATIC, cs46, "getEntityRenderTypeLegacy", "(Ljava/lang/Object;Lnet/minecraft/world/entity/LivingEntity;ZZZ)Lnet/minecraft/client/renderer/rendertype/RenderType;", false);

        registerMethod(renLayerCls, "getTextureLocation", "(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/resources/Identifier;",
                Opcodes.INVOKESTATIC, cs46, "getEntityTextureLocation", "(Ljava/lang/Object;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/resources/Identifier;", false);
        registerMethod(renLayerCls, "render",
                "(Lcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;ILnet/minecraft/world/entity/Entity;FFFFFF)V",
                Opcodes.INVOKESTATIC, cs46, "renderLayerLegacy",
                "(Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;ILnet/minecraft/world/entity/Entity;FFFFFF)V", false);
        registerMethod(renLayerCls, "renderColoredCutoutModel",
                "(Lnet/minecraft/client/model/EntityModel;Lnet/minecraft/resources/Identifier;Lcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;I)V",
                Opcodes.INVOKESTATIC, cs46, "renderColoredCutoutModelLegacy",
                "(Lnet/minecraft/client/model/EntityModel;Lnet/minecraft/resources/Identifier;Lcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;I)V", false);
        registerMethod(renLayerCls, "renderColoredCutoutModel",
                "(Lnet/minecraft/client/model/EntityModel;Lnet/minecraft/resources/Identifier;Lcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFF)V",
                Opcodes.INVOKESTATIC, cs46, "renderColoredCutoutModelLegacy",
                "(Lnet/minecraft/client/model/EntityModel;Lnet/minecraft/resources/Identifier;Lcom/mojang/blaze3d/vertex/PoseStack;L" + cs46 + "$MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFF)V", false);
        registerMethod(armorLayerCls, "getArmorModel", "(Lnet/minecraft/world/entity/EquipmentSlot;)Lnet/minecraft/client/model/HumanoidModel;",
                Opcodes.INVOKESTATIC, cs46, "getArmorModelLegacy", "(Ljava/lang/Object;Lnet/minecraft/world/entity/EquipmentSlot;)Lnet/minecraft/client/model/HumanoidModel;", false);
        registerMethod(armorLayerCls, "getArmorModelHook", "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/client/model/HumanoidModel;)Lnet/minecraft/client/model/Model;",
                Opcodes.INVOKESTATIC, cs46, "getArmorModelHookLegacy", "(Ljava/lang/Object;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/client/model/HumanoidModel;)Lnet/minecraft/client/model/Model;", false);
        registerMethod(armorLayerCls, "setPartVisibility", "(Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/world/entity/EquipmentSlot;)V",
                Opcodes.INVOKESTATIC, cs46, "setPartVisibilityLegacy", "(Ljava/lang/Object;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/world/entity/EquipmentSlot;)V", false);

        String ersCls = "net/minecraft/client/renderer/entity/state/EntityRenderState";
        registerMethod(ersCls, "setRenderData", "(Lnet/minecraft/util/context/ContextKey;Ljava/lang/Object;)V",
                Opcodes.INVOKESTATIC, vt46, "setRenderData", "(Ljava/lang/Object;Lnet/minecraft/util/context/ContextKey;Ljava/lang/Object;)V", false);
        registerMethod(ersCls, "getRenderDataOrDefault", "(Lnet/minecraft/util/context/ContextKey;Ljava/lang/Object;)Ljava/lang/Object;",
                Opcodes.INVOKESTATIC, vt46, "getRenderDataOrDefault", "(Ljava/lang/Object;Lnet/minecraft/util/context/ContextKey;Ljava/lang/Object;)Ljava/lang/Object;", false);
        registerMethod(ersCls, "getRenderData", "(Lnet/minecraft/util/context/ContextKey;)Ljava/lang/Object;",
                Opcodes.INVOKESTATIC, vt46, "getRenderData", "(Ljava/lang/Object;Lnet/minecraft/util/context/ContextKey;)Ljava/lang/Object;", false);
        registerMethod(ersCls, "getRenderDataOrThrow", "(Lnet/minecraft/util/context/ContextKey;)Ljava/lang/Object;",
                Opcodes.INVOKESTATIC, vt46, "getRenderDataOrThrow", "(Ljava/lang/Object;Lnet/minecraft/util/context/ContextKey;)Ljava/lang/Object;", false);
        for (String extraRenderStateOwner : new String[]{
                "net/minecraft/client/renderer/state/level/LevelRenderState",
                "net/minecraft/client/renderer/state/MapRenderState",
                "net/minecraft/client/renderer/state/MapRenderState$MapDecorationRenderState"
        }) {
            registerMethod(extraRenderStateOwner, "setRenderData", "(Lnet/minecraft/util/context/ContextKey;Ljava/lang/Object;)V",
                    Opcodes.INVOKESTATIC, vt46, "setRenderData", "(Ljava/lang/Object;Lnet/minecraft/util/context/ContextKey;Ljava/lang/Object;)V", false);
            registerMethod(extraRenderStateOwner, "getRenderDataOrDefault", "(Lnet/minecraft/util/context/ContextKey;Ljava/lang/Object;)Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC, vt46, "getRenderDataOrDefault", "(Ljava/lang/Object;Lnet/minecraft/util/context/ContextKey;Ljava/lang/Object;)Ljava/lang/Object;", false);
            registerMethod(extraRenderStateOwner, "getRenderData", "(Lnet/minecraft/util/context/ContextKey;)Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC, vt46, "getRenderData", "(Ljava/lang/Object;Lnet/minecraft/util/context/ContextKey;)Ljava/lang/Object;", false);
            registerMethod(extraRenderStateOwner, "getRenderDataOrThrow", "(Lnet/minecraft/util/context/ContextKey;)Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC, vt46, "getRenderDataOrThrow", "(Ljava/lang/Object;Lnet/minecraft/util/context/ContextKey;)Ljava/lang/Object;", false);
        }

        registerMethod("net/minecraft/client/renderer/texture/AbstractTexture", "getId", "()I",
                Opcodes.INVOKESTATIC, cs46, "getTextureIdLegacy", "(Lnet/minecraft/client/renderer/texture/AbstractTexture;)I", false);
        registerMethod("net/minecraft/client/renderer/texture/AbstractTexture", "bind", "()V",
                Opcodes.INVOKESTATIC, cs46, "bindTextureLegacy", "(Lnet/minecraft/client/renderer/texture/AbstractTexture;)V", false);
        registerMethod("net/minecraft/client/particle/Particle", "getLightColor", "(F)I",
                Opcodes.INVOKESTATIC, cs46, "getParticleLightColor", "(Lnet/minecraft/client/particle/Particle;F)I", false);
        registerMethod("net/minecraft/client/particle/Particle", "getPos", "()Lnet/minecraft/world/phys/Vec3;",
                Opcodes.INVOKESTATIC, cs46, "getParticlePos", "(Lnet/minecraft/client/particle/Particle;)Lnet/minecraft/world/phys/Vec3;", false);

        // v48 constructor factories (ServerBossEvent, DynamicTexture, Vec3, AABB, ThrownSplashPotion, ClientboundTeleportEntityPacket, PackMetadataSection)
        String ent48 = "io/github/mcbridge/shim/mc/LegacyEntityBridge";
        registerConstructorFactory(
                "net/minecraft/server/level/ServerBossEvent",
                "(Lnet/minecraft/network/chat/Component;Lnet/minecraft/world/BossEvent$BossBarColor;Lnet/minecraft/world/BossEvent$BossBarOverlay;)V",
                ent48, "createServerBossEvent",
                "(Lnet/minecraft/network/chat/Component;Lnet/minecraft/world/BossEvent$BossBarColor;Lnet/minecraft/world/BossEvent$BossBarOverlay;)Lnet/minecraft/server/level/ServerBossEvent;"
        );
        registerConstructorFactory(
                "net/minecraft/client/renderer/texture/DynamicTexture",
                "(Lcom/mojang/blaze3d/platform/NativeImage;)V",
                cs46, "createDynamicTexture",
                "(Lcom/mojang/blaze3d/platform/NativeImage;)Lnet/minecraft/client/renderer/texture/DynamicTexture;"
        );
        registerConstructorFactory(
                "net/minecraft/client/renderer/texture/DynamicTexture",
                "(IIZ)V",
                cs46, "createDynamicTexture",
                "(IIZ)Lnet/minecraft/client/renderer/texture/DynamicTexture;"
        );
        registerConstructorFactory(
                "net/minecraft/world/phys/Vec3",
                "(Lorg/joml/Vector3f;)V",
                ent48, "createVec3FromVector3f",
                "(Lorg/joml/Vector3f;)Lnet/minecraft/world/phys/Vec3;"
        );
        registerConstructorFactory(
                "net/minecraft/world/phys/AABB",
                "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)V",
                ent48, "createAabbFromBlockPos",
                "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/AABB;"
        );
        for (String splashOwner : new String[]{
                "net/minecraft/world/entity/projectile/ThrownSplashPotion",
                "net/minecraft/world/entity/projectile/throwableitemprojectile/ThrownSplashPotion"
        }) {
            registerConstructorFactory(
                    splashOwner,
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)V",
                    ent48, "createThrownSplashPotion",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/entity/projectile/throwableitemprojectile/ThrownSplashPotion;"
            );
        }
        registerConstructorFactory(
                "net/minecraft/network/protocol/game/ClientboundTeleportEntityPacket",
                "(Lnet/minecraft/world/entity/Entity;)V",
                ent48, "createClientboundTeleportEntityPacket",
                "(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/network/protocol/game/ClientboundTeleportEntityPacket;"
        );
        registerConstructorFactory(
                "net/minecraft/server/packs/metadata/pack/PackMetadataSection",
                "(Lnet/minecraft/network/chat/Component;I)V",
                wgNet, "createPackMetadataSection",
                "(Lnet/minecraft/network/chat/Component;I)Lnet/minecraft/server/packs/metadata/pack/PackMetadataSection;"
        );
        registerConstructorFactory(
                "net/minecraft/server/packs/metadata/pack/PackMetadataSection",
                "(Lnet/minecraft/network/chat/Component;ILjava/util/Map;)V",
                wgNet, "createPackMetadataSection",
                "(Lnet/minecraft/network/chat/Component;ILjava/util/Map;)Lnet/minecraft/server/packs/metadata/pack/PackMetadataSection;"
        );

        // v49 method redirects (Holder.getDelegate/getData/get/getTagKeys, Registry/MappedRegistry,
        // Player.drop, BlockState.canEntityDestroy/getFriction, Direction.getNormal, BlockSource, ItemStack,
        // Item, EyeOfEnder, PacketFlow, ClientPacketListener, MobSpawnSettings.Builder, SoundManager,
        // NativeImage, LevelRenderer.getLightColor, Sheets.addWoodType, EventBus.postReturningBool)
        for (String hOwner : new String[]{"net/minecraft/core/Holder", "net/minecraft/core/Holder$Reference"}) {
            registerMethod(hOwner, "getDelegate", "()Lnet/minecraft/core/Holder;",
                    Opcodes.INVOKESTATIC, cr, "getHolderDelegate", "(Lnet/minecraft/core/Holder;)Lnet/minecraft/core/Holder;", false);
            registerMethod(hOwner, "getData", "(L" + cr + "$DataMapType;)Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC, cr, "getHolderData", "(Lnet/minecraft/core/Holder;L" + cr + "$DataMapType;)Ljava/lang/Object;", false);
            registerMethod(hOwner, "get", "()Ljava/lang/Object;",
                    Opcodes.INVOKESTATIC, wgNet, "holderGet", "(Lnet/minecraft/core/Holder;)Ljava/lang/Object;", false);
            registerMethod(hOwner, "getTagKeys", "()Ljava/util/stream/Stream;",
                    Opcodes.INVOKESTATIC, wgNet, "holderGetTagKeys", "(Lnet/minecraft/core/Holder;)Ljava/util/stream/Stream;", false);
        }

        String regCls = "net/minecraft/core/Registry";
        registerMethod(regCls, "getHolder", "(I)Ljava/util/Optional;",
                Opcodes.INVOKESTATIC, wgNet, "registryGetHolderById", "(Lnet/minecraft/core/Registry;I)Ljava/util/Optional;", false);
        registerMethod(regCls, "getTag", "(Lnet/minecraft/tags/TagKey;)Ljava/util/Optional;",
                Opcodes.INVOKESTATIC, wgNet, "registryGetTag", "(Lnet/minecraft/core/Registry;Lnet/minecraft/tags/TagKey;)Ljava/util/Optional;", false);
        registerMethod(regCls, "holders", "()Ljava/util/stream/Stream;",
                Opcodes.INVOKESTATIC, wgNet, "registryHolders", "(Lnet/minecraft/core/Registry;)Ljava/util/stream/Stream;", false);
        registerMethod(regCls, "containsValue", "(Ljava/lang/Object;)Z",
                Opcodes.INVOKESTATIC, wgNet, "registryContainsValue", "(Lnet/minecraft/core/Registry;Ljava/lang/Object;)Z", false);
        registerMethod(regCls, "addAlias", "(Lnet/minecraft/resources/Identifier;Lnet/minecraft/resources/Identifier;)V",
                Opcodes.INVOKESTATIC, wgNet, "registryAddAlias", "(Lnet/minecraft/core/Registry;Lnet/minecraft/resources/Identifier;Lnet/minecraft/resources/Identifier;)V", false);
        registerMethod("net/minecraft/core/MappedRegistry", "unfreeze", "(Z)V",
                Opcodes.INVOKESTATIC, wgNet, "mappedRegistryUnfreeze", "(Lnet/minecraft/core/MappedRegistry;Z)V", false);

        registerMethod("net/minecraft/world/entity/player/Player", "drop",
                "(Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/entity/item/ItemEntity;",
                Opcodes.INVOKESTATIC, ent48, "dropPlayerItem",
                "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/entity/item/ItemEntity;", false);
        registerMethod("net/minecraft/world/entity/player/Player", "drop",
                "(Lnet/minecraft/world/item/ItemStack;ZZ)Lnet/minecraft/world/entity/item/ItemEntity;",
                Opcodes.INVOKESTATIC, ent48, "dropPlayerItem",
                "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;ZZ)Lnet/minecraft/world/entity/item/ItemEntity;", false);

        registerMethod("net/minecraft/world/level/block/Block", "canEntityDestroy",
                "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)Z",
                Opcodes.INVOKESTATIC, wgNet, "canEntityDestroyBlock",
                "(Lnet/minecraft/world/level/block/Block;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)Z", false);

        for (String bsCls49 : new String[]{
                "net/minecraft/world/level/block/state/BlockState",
                "net/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase"
        }) {
            registerMethod(bsCls49, "canEntityDestroy",
                    "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)Z",
                    Opcodes.INVOKESTATIC, wgNet, "canEntityDestroyBlock",
                    "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)Z", false);
            registerMethod(bsCls49, "getFriction",
                    "(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)F",
                    Opcodes.INVOKESTATIC, ent48, "getBlockStateFriction",
                    "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)F", false);
        }

        registerMethod("net/minecraft/core/Direction", "getNormal", "()Lnet/minecraft/core/Vec3i;",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/core/Direction", "getUnitVec3i", "()Lnet/minecraft/core/Vec3i;", false);
        registerMethod("net/minecraft/core/dispenser/BlockSource", "getLevel", "()Lnet/minecraft/server/level/ServerLevel;",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/core/dispenser/BlockSource", "level", "()Lnet/minecraft/server/level/ServerLevel;", false);
        registerMethod("net/minecraft/core/dispenser/BlockSource", "getPos", "()Lnet/minecraft/core/BlockPos;",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/core/dispenser/BlockSource", "pos", "()Lnet/minecraft/core/BlockPos;", false);

        String stackCls49 = "net/minecraft/world/item/ItemStack";
        registerMethod(stackCls49, "canPerformAction", "(L" + cr + "$ItemAbility;)Z",
                Opcodes.INVOKESTATIC, ta47, "itemStackCanPerformAction", "(Lnet/minecraft/world/item/ItemStack;L" + cr + "$ItemAbility;)Z", false);
        registerMethod(stackCls49, "getEquipmentSlot", "()Lnet/minecraft/world/entity/EquipmentSlot;",
                Opcodes.INVOKESTATIC, ta47, "getItemStackEquipmentSlot", "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/entity/EquipmentSlot;", false);
        registerMethod(stackCls49, "getCraftingRemainingItem", "()Lnet/minecraft/world/item/ItemStack;",
                Opcodes.INVOKESTATIC, ta47, "getCraftingRemainingItem", "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;", false);
        registerMethod(stackCls49, "hasCraftingRemainingItem", "()Z",
                Opcodes.INVOKESTATIC, ta47, "hasCraftingRemainingItem", "(Lnet/minecraft/world/item/ItemStack;)Z", false);
        registerMethod(stackCls49, "of", "(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/item/ItemStack;",
                Opcodes.INVOKESTATIC, wgNet, "itemStackOfTag", "(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/item/ItemStack;", false);
        registerMethod(stackCls49, "isSameItemSameTags", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z",
                Opcodes.INVOKESTATIC, stackCls49, "isSameItemSameComponents", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z", false);
        registerMethod(stackCls49, "getCapability", "(L" + cr + "$ItemCapability;Ljava/lang/Object;)Ljava/lang/Object;",
                Opcodes.INVOKESTATIC, cr, "getItemStackCapability", "(Lnet/minecraft/world/item/ItemStack;L" + cr + "$ItemCapability;Ljava/lang/Object;)Ljava/lang/Object;", false);

        registerMethod(itmCls, "appendHoverText",
                "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/Item$TooltipContext;Ljava/util/List;Lnet/minecraft/world/item/TooltipFlag;)V",
                Opcodes.INVOKESTATIC, ta47, "noopAppendHoverText",
                "(Lnet/minecraft/world/item/Item;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/Item$TooltipContext;Ljava/util/List;Lnet/minecraft/world/item/TooltipFlag;)V", false);
        registerMethod("net/minecraft/world/item/Item$Properties", "factions$withShiftDescription",
                "()Lnet/minecraft/world/item/Item$Properties;",
                Opcodes.INVOKESTATIC, ta47, "withShiftDescription", "(Lnet/minecraft/world/item/Item$Properties;)Lnet/minecraft/world/item/Item$Properties;", false);

        registerMethod("net/minecraft/world/entity/projectile/EyeOfEnder", "signalTo", "(Lnet/minecraft/core/BlockPos;)V",
                Opcodes.INVOKESTATIC, ent48, "eyeOfEnderSignalTo", "(Lnet/minecraft/world/entity/projectile/EyeOfEnder;Lnet/minecraft/core/BlockPos;)V", false);

        String netPkg = "io/github/mcbridge/shim/forge/LegacyNetworkAndHooksBridge";
        registerMethod("net/minecraft/network/protocol/PacketFlow", "isClientbound", "()Z",
                Opcodes.INVOKESTATIC, netPkg, "isClientbound", "(Lnet/minecraft/network/protocol/PacketFlow;)Z", false);
        registerMethod("net/minecraft/client/multiplayer/ClientPacketListener", "send",
                "(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V",
                Opcodes.INVOKESTATIC, netPkg, "sendToServer",
                "(Lnet/minecraft/client/multiplayer/ClientPacketListener;Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V", false);

        registerMethod("net/minecraft/world/level/biome/MobSpawnSettings$Builder", "addSpawn",
                "(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/world/level/biome/MobSpawnSettings$SpawnerData;)Lnet/minecraft/world/level/biome/MobSpawnSettings$Builder;",
                Opcodes.INVOKESTATIC, wgNet, "addBiomeSpawn",
                "(Lnet/minecraft/world/level/biome/MobSpawnSettings$Builder;Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/world/level/biome/MobSpawnSettings$SpawnerData;)Lnet/minecraft/world/level/biome/MobSpawnSettings$Builder;", false);

        registerMethod("net/minecraft/world/ContainerHelper", "loadAllItems", "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/NonNullList;)V",
                Opcodes.INVOKESTATIC, wgNet, "noopLoadAllItems", "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/NonNullList;)V", false);
        registerMethod(beCls, "load", "(Lnet/minecraft/nbt/CompoundTag;)V",
                Opcodes.INVOKESTATIC, wgNet, "noopBlockEntityLoad", "(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/nbt/CompoundTag;)V", false);
        registerMethod(beCls, "saveAdditional", "(Lnet/minecraft/nbt/CompoundTag;)V",
                Opcodes.INVOKESTATIC, wgNet, "noopBlockEntitySaveAdditional", "(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/nbt/CompoundTag;)V", false);
        registerMethod("net/minecraft/server/MinecraftServer", "getLootData", "()L" + wgNet + "$LootDataManager;",
                Opcodes.INVOKESTATIC, wgNet, "getServerLootData", "(Lnet/minecraft/server/MinecraftServer;)L" + wgNet + "$LootDataManager;", false);

        registerMethod("net/minecraft/client/sounds/SoundManager", "play", "(Lnet/minecraft/client/resources/sounds/SoundInstance;)V",
                Opcodes.INVOKESTATIC, cs46, "playSound", "(Lnet/minecraft/client/sounds/SoundManager;Lnet/minecraft/client/resources/sounds/SoundInstance;)V", false);
        registerMethod("com/mojang/blaze3d/platform/NativeImage", "setPixelRGBA", "(III)V",
                Opcodes.INVOKEVIRTUAL, "com/mojang/blaze3d/platform/NativeImage", "setPixelABGR", "(III)V", false);
        registerMethod("com/mojang/blaze3d/platform/NativeImage", "getPixelRGBA", "(II)I",
                Opcodes.INVOKESTATIC, cs46, "getPixelABGR", "(Lcom/mojang/blaze3d/platform/NativeImage;II)I", false);
        registerMethod("com/mojang/blaze3d/platform/NativeImage", "getPixelsRGBA", "()[I",
                Opcodes.INVOKEVIRTUAL, "com/mojang/blaze3d/platform/NativeImage", "getPixelsABGR", "()[I", false);
        registerMethod("net/minecraft/client/renderer/LevelRenderer", "getLightColor",
                "(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;)I",
                Opcodes.INVOKESTATIC, cs46, "getLightColor",
                "(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;)I", false);
        registerMethod("net/minecraft/client/renderer/Sheets", "addWoodType", "(Lnet/minecraft/world/level/block/state/properties/WoodType;)V",
                Opcodes.INVOKESTATIC, cs46, "noopAddWoodType", "(Lnet/minecraft/world/level/block/state/properties/WoodType;)V", false);

        String busCls = "io/github/mcbridge/shim/forge/LegacyEventBusBridge";
        String modEvtCls = "io/github/mcbridge/shim/forge/LegacyModBusEventsBridge";
        registerMethod(busCls, "post", "(L" + modEvtCls + "$Event;)Z",
                Opcodes.INVOKESTATIC, busCls, "postReturningBool", "(L" + busCls + ";L" + modEvtCls + "$Event;)Z", true);
        registerMethod(modEvtCls + "$ItemAttributeModifierEvent", "replaceModifier",
                "(Lnet/minecraft/core/Holder;Lnet/minecraft/world/entity/ai/attributes/AttributeModifier;Lnet/minecraft/world/entity/EquipmentSlotGroup;)V",
                Opcodes.INVOKESTATIC, modEvtCls + "$ItemAttributeModifierEvent", "replaceModifierVoid",
                "(L" + modEvtCls + "$ItemAttributeModifierEvent;Lnet/minecraft/core/Holder;Lnet/minecraft/world/entity/ai/attributes/AttributeModifier;Lnet/minecraft/world/entity/EquipmentSlotGroup;)V", false);

        // v50 field and method redirects (NeoForgeMod holders, ItemTags.FLOWERS, ParticleTypes.ENTITY_EFFECT,
        // ServerPlayer, Entity, Inventory, FoodProperties, ItemStack, DyeItem, EnchantmentHelper, ContainerHelper,
        // AttributeInstance, BlockSource, MinecraftServer, EntityType.spawn, FlyingPathNavigation, CommandSourceStack,
        // FriendlyByteBuf, Explosion, Block/BlockState/BonemealableBlock, TriState, WalkNodeEvaluator,
        // ClientboundBlockEntityDataPacket, DensityFunction)
        String nfmCls = cr + "$NeoForgeMod";
        registerField(nfmCls, "WATER_TYPE", "Lnet/minecraft/core/Holder;",
                nfmCls, "WATER_TYPE_HOLDER", "Lnet/minecraft/core/Holder;");
        registerField(nfmCls, "LAVA_TYPE", "Lnet/minecraft/core/Holder;",
                nfmCls, "LAVA_TYPE_HOLDER", "Lnet/minecraft/core/Holder;");
        registerField("net/minecraft/tags/ItemTags", "FLOWERS", "Lnet/minecraft/tags/TagKey;",
                wgNet, "ITEM_TAG_FLOWERS", "Lnet/minecraft/tags/TagKey;");
        registerField("net/minecraft/core/particles/ParticleTypes", "ENTITY_EFFECT", "Lnet/minecraft/core/particles/SimpleParticleType;",
                "net/minecraft/core/particles/ParticleTypes", "BUBBLE", "Lnet/minecraft/core/particles/SimpleParticleType;");

        String spCls50 = "net/minecraft/server/level/ServerPlayer";
        registerMethod(spCls50, "serverLevel", "()Lnet/minecraft/server/level/ServerLevel;",
                Opcodes.INVOKEVIRTUAL, spCls50, "level", "()Lnet/minecraft/server/level/ServerLevel;", false);
        registerMethod(spCls50, "getRespawnDimension", "()Lnet/minecraft/resources/ResourceKey;",
                Opcodes.INVOKESTATIC, ent48, "getRespawnDimension", "(Lnet/minecraft/server/level/ServerPlayer;)Lnet/minecraft/resources/ResourceKey;", false);
        registerMethod(spCls50, "getRespawnPosition", "()Lnet/minecraft/core/BlockPos;",
                Opcodes.INVOKESTATIC, ent48, "getRespawnPosition", "(Lnet/minecraft/server/level/ServerPlayer;)Lnet/minecraft/core/BlockPos;", false);

        String entCls50 = "net/minecraft/world/entity/Entity";
        registerMethod(entCls50, "getPersistentData", "()Lnet/minecraft/nbt/CompoundTag;",
                Opcodes.INVOKESTATIC, ent48, "getPersistentData", "(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/nbt/CompoundTag;", false);
        registerMethod(entCls50, "setSecondsOnFire", "(I)V",
                Opcodes.INVOKESTATIC, ent48, "setSecondsOnFire", "(Lnet/minecraft/world/entity/Entity;I)V", false);
        registerMethod(entCls50, "getMyRidingOffset", "()D",
                Opcodes.INVOKESTATIC, ent48, "getMyRidingOffset", "(Lnet/minecraft/world/entity/Entity;)D", false);

        registerMethod("net/minecraft/world/entity/player/Inventory", "getSelected", "()Lnet/minecraft/world/item/ItemStack;",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/world/entity/player/Inventory", "getSelectedItem", "()Lnet/minecraft/world/item/ItemStack;", false);
        registerMethod("net/minecraft/world/food/FoodProperties", "isMeat", "()Z",
                Opcodes.INVOKESTATIC, ta47, "isFoodMeat", "(Lnet/minecraft/world/food/FoodProperties;)Z", false);

        registerMethod(stackCls49, "canEquip", "(Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/world/entity/LivingEntity;)Z",
                Opcodes.INVOKESTATIC, ta47, "canEquipItemStack", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/world/entity/LivingEntity;)Z", false);
        registerMethod(stackCls49, "getCraftingRemainder", "()Lnet/minecraft/world/item/ItemStackTemplate;",
                Opcodes.INVOKESTATIC, ta47, "getItemStackCraftingRemainder", "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStackTemplate;", false);
        registerMethod(stackCls49, "save", "(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/nbt/CompoundTag;",
                Opcodes.INVOKESTATIC, ta47, "saveItemStack", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/nbt/CompoundTag;", false);
        registerMethod(stackCls49, "save", "(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/Tag;)Lnet/minecraft/nbt/Tag;",
                Opcodes.INVOKESTATIC, ta47, "saveItemStackWithLookup", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/Tag;)Lnet/minecraft/nbt/Tag;", false);
        registerMethod(stackCls49, "parseOptional", "(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/item/ItemStack;",
                Opcodes.INVOKESTATIC, ta47, "parseOptionalItemStack", "(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/item/ItemStack;", false);
        registerMethod(stackCls49, "hurt", "(ILnet/minecraft/util/RandomSource;Lnet/minecraft/server/level/ServerPlayer;)Z",
                Opcodes.INVOKESTATIC, ta47, "hurtItemStack", "(Lnet/minecraft/world/item/ItemStack;ILnet/minecraft/util/RandomSource;Lnet/minecraft/server/level/ServerPlayer;)Z", false);
        registerMethod(stackCls49, "getAttributeModifiers", "(Lnet/minecraft/world/entity/EquipmentSlot;)Lcom/google/common/collect/Multimap;",
                Opcodes.INVOKESTATIC, ta47, "getItemStackAttributeModifiers", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;)Lcom/google/common/collect/Multimap;", false);
        registerMethod(stackCls49, "getEnchantmentLevel", "(Lnet/minecraft/core/Holder;)I",
                Opcodes.INVOKESTATIC, ta47, "itemStackGetEnchantmentLevel", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Holder;)I", false);
        registerMethod(stackCls49, "supportsEnchantment", "(Lnet/minecraft/core/Holder;)Z",
                Opcodes.INVOKESTATIC, ta47, "itemStackSupportsEnchantment", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Holder;)Z", false);

        registerMethod("net/minecraft/world/item/DyeItem", "getDyeColor", "()Lnet/minecraft/world/item/DyeColor;",
                Opcodes.INVOKESTATIC, ta47, "getDyeItemColor", "(Lnet/minecraft/world/item/DyeItem;)Lnet/minecraft/world/item/DyeColor;", false);
        registerMethod("net/minecraft/world/item/enchantment/EnchantmentHelper", "getItemEnchantmentLevel",
                "(Lnet/minecraft/world/item/enchantment/Enchantment;Lnet/minecraft/world/item/ItemStack;)I",
                Opcodes.INVOKESTATIC, ta47, "getItemEnchantmentLevel",
                "(Lnet/minecraft/world/item/enchantment/Enchantment;Lnet/minecraft/world/item/ItemStack;)I", false);
        registerMethod("net/minecraft/world/ContainerHelper", "saveAllItems",
                "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/NonNullList;)Lnet/minecraft/nbt/CompoundTag;",
                Opcodes.INVOKESTATIC, wgNet, "saveAllContainerItems",
                "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/NonNullList;)Lnet/minecraft/nbt/CompoundTag;", false);
        registerMethod("net/minecraft/world/entity/ai/attributes/AttributeInstance", "hasModifier",
                "(Lnet/minecraft/world/entity/ai/attributes/AttributeModifier;)Z",
                Opcodes.INVOKESTATIC, ent48, "hasAttributeModifier",
                "(Lnet/minecraft/world/entity/ai/attributes/AttributeInstance;Lnet/minecraft/world/entity/ai/attributes/AttributeModifier;)Z", false);
        registerMethod("net/minecraft/core/dispenser/BlockSource", "getBlockState", "()Lnet/minecraft/world/level/block/state/BlockState;",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/core/dispenser/BlockSource", "state", "()Lnet/minecraft/world/level/block/state/BlockState;", false);
        registerMethod("net/minecraft/server/MinecraftServer", "getStructureManager",
                "()Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/server/MinecraftServer", "getStructureTemplateManager",
                "()Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;", false);
        registerMethod("net/minecraft/world/entity/EntityType", "spawn",
                "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/EntitySpawnReason;ZZ)Lnet/minecraft/world/entity/Entity;",
                Opcodes.INVOKESTATIC, ent48, "spawnEntityWithPlayer",
                "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/EntitySpawnReason;ZZ)Lnet/minecraft/world/entity/Entity;", false);
        registerMethod("net/minecraft/world/entity/ai/navigation/FlyingPathNavigation", "setCanPassDoors", "(Z)V",
                Opcodes.INVOKESTATIC, ent48, "noopSetCanPassDoors", "(Lnet/minecraft/world/entity/ai/navigation/FlyingPathNavigation;Z)V", false);
        registerMethod("net/minecraft/world/entity/ai/navigation/GroundPathNavigation", "setCanPassDoors", "(Z)V",
                Opcodes.INVOKESTATIC, ent48, "setCanPassDoors", "(Lnet/minecraft/world/entity/ai/navigation/PathNavigation;Z)V", false);
        registerMethod("net/minecraft/world/entity/ai/navigation/PathNavigation", "setCanPassDoors", "(Z)V",
                Opcodes.INVOKESTATIC, ent48, "setCanPassDoors", "(Lnet/minecraft/world/entity/ai/navigation/PathNavigation;Z)V", false);
        registerMethod("net/minecraft/commands/CommandSourceStack", "hasPermission", "(I)Z",
                Opcodes.INVOKESTATIC, ent48, "hasCommandPermission", "(Lnet/minecraft/commands/CommandSourceStack;I)Z", false);
        registerMethod("net/minecraft/network/FriendlyByteBuf", "readItem", "()Lnet/minecraft/world/item/ItemStack;",
                Opcodes.INVOKESTATIC, ent48, "readFriendlyBufItem", "(Lnet/minecraft/network/FriendlyByteBuf;)Lnet/minecraft/world/item/ItemStack;", false);
        registerMethod("net/minecraft/network/FriendlyByteBuf", "writeItem", "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/network/FriendlyByteBuf;",
                Opcodes.INVOKESTATIC, ent48, "writeFriendlyBufItem", "(Lnet/minecraft/network/FriendlyByteBuf;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/network/FriendlyByteBuf;", false);
        registerMethod("net/minecraft/world/level/Explosion", "explode", "()V",
                Opcodes.INVOKESTATIC, ent48, "noopExplosionExplode", "(Lnet/minecraft/world/level/Explosion;)V", false);
        registerMethod("net/minecraft/world/level/Explosion", "finalizeExplosion", "(Z)V",
                Opcodes.INVOKESTATIC, ent48, "noopExplosionFinalize", "(Lnet/minecraft/world/level/Explosion;Z)V", false);

        registerMethod("net/minecraft/world/level/block/Block", "getSoundType",
                "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/level/block/SoundType;",
                Opcodes.INVOKESTATIC, wgNet, "getBlockSoundType",
                "(Lnet/minecraft/world/level/block/Block;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/level/block/SoundType;", false);
        registerMethod("net/minecraft/world/level/block/Block", "playerDestroy",
                "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/item/ItemStack;)V",
                Opcodes.INVOKESTATIC, wgNet, "legacyPlayerDestroy",
                "(Lnet/minecraft/world/level/block/Block;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/item/ItemStack;)V", false);
        registerMethod("net/minecraft/world/level/block/Block", "onDestroyedByPlayer",
                "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/world/level/material/FluidState;)Z",
                Opcodes.INVOKESTATIC, wgNet, "legacyOnDestroyedByPlayer",
                "(Lnet/minecraft/world/level/block/Block;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/world/level/material/FluidState;)Z", false);

        for (String blkOwner50 : new String[]{
                "net/minecraft/world/level/block/Block",
                "net/minecraft/world/level/block/BaseEntityBlock",
                "net/minecraft/world/level/block/state/BlockBehaviour"
        }) {
            registerMethod(blkOwner50, "onRemove",
                    "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)V",
                    Opcodes.INVOKESTATIC, wgNet, "legacyBlockOnRemove",
                    "(Lnet/minecraft/world/level/block/Block;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)V", false);
            registerMethod(blkOwner50, "updateShape",
                    "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
                    Opcodes.INVOKESTATIC, wgNet, "legacyUpdateShape",
                    "(Lnet/minecraft/world/level/block/Block;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;", false);
        }

        for (String bsCls49 : new String[]{
                "net/minecraft/world/level/block/state/BlockState",
                "net/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase"
        }) {
            registerMethod(bsCls49, "isLadder",
                    "(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/LivingEntity;)Z",
                    Opcodes.INVOKESTATIC, wgNet, "isBlockStateLadder",
                    "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/LivingEntity;)Z", false);
            registerMethod(bsCls49, "canSustainPlant",
                    "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/util/TriState;",
                    Opcodes.INVOKESTATIC, wgNet, "canBlockStateSustainPlant",
                    "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/util/TriState;", false);
        }

        registerMethod("net/minecraft/util/TriState", "isFalse", "()Z",
                Opcodes.INVOKESTATIC, wgNet, "isTriStateFalse", "(Lnet/minecraft/util/TriState;)Z", false);
        registerMethod("net/minecraft/util/TriState", "isTrue", "()Z",
                Opcodes.INVOKESTATIC, wgNet, "isTriStateTrue", "(Lnet/minecraft/util/TriState;)Z", false);
        registerMethod("net/minecraft/util/TriState", "isDefault", "()Z",
                Opcodes.INVOKESTATIC, wgNet, "isTriStateDefault", "(Lnet/minecraft/util/TriState;)Z", false);

        registerMethod("net/minecraft/world/level/block/BonemealableBlock", "isValidBonemealTarget",
                "(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Z",
                Opcodes.INVOKESTATIC, wgNet, "legacyIsValidBonemealTarget",
                "(Lnet/minecraft/world/level/block/BonemealableBlock;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Z", false);
        registerMethod("net/minecraft/world/level/block/BonemealableBlock", "performBonemeal",
                "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
                Opcodes.INVOKESTATIC, wgNet, "legacyPerformBonemeal",
                "(Lnet/minecraft/world/level/block/BonemealableBlock;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V", false);

        registerMethod("net/minecraft/world/level/pathfinder/WalkNodeEvaluator", "getBlockPathTypeStatic",
                "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos$MutableBlockPos;)Lnet/minecraft/world/level/pathfinder/PathType;",
                Opcodes.INVOKESTATIC, wgNet, "getWalkNodePathTypeStatic",
                "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos$MutableBlockPos;)Lnet/minecraft/world/level/pathfinder/PathType;", false);
        registerMethod("net/minecraft/network/protocol/game/ClientboundBlockEntityDataPacket", "create",
                "(Lnet/minecraft/world/level/block/entity/BlockEntity;Ljava/util/function/Function;)Lnet/minecraft/network/protocol/game/ClientboundBlockEntityDataPacket;",
                Opcodes.INVOKESTATIC, wgNet, "createBlockEntityDataPacket",
                "(Lnet/minecraft/world/level/block/entity/BlockEntity;Ljava/util/function/Function;)Lnet/minecraft/network/protocol/game/ClientboundBlockEntityDataPacket;", false);
        registerMethod("net/minecraft/world/level/levelgen/densityfunction/DensityFunction", "compute",
                "(L" + wgNet + "$FunctionContext;)D",
                Opcodes.INVOKESTATIC, wgNet, "computeDensityFunction",
                "(Lnet/minecraft/world/level/levelgen/densityfunction/DensityFunction;L" + wgNet + "$FunctionContext;)D", false);
        registerMethod("net/minecraft/world/level/levelgen/densityfunction/DensityFunction", "clamp",
                "(DD)Lnet/minecraft/world/level/levelgen/densityfunction/DensityFunction;",
                Opcodes.INVOKESTATIC, wgNet, "clampDensityFunction",
                "(Lnet/minecraft/world/level/levelgen/densityfunction/DensityFunction;DD)Lnet/minecraft/world/level/levelgen/densityfunction/DensityFunction;", false);

        for (String hItemOwner : new String[]{
                "net/minecraft/world/item/Item",
                ta47 + "$LegacySwordItem",
                ta47 + "$LegacyDiggerItem",
                ta47 + "$LegacyPickaxeItem",
                ta47 + "$LegacyAxeItem",
                ta47 + "$LegacyShovelItem",
                ta47 + "$LegacyHoeItem",
                ta47 + "$LegacyArmorItem"
        }) {
            registerMethod(hItemOwner, "hurtEnemy",
                    "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;)Z",
                    Opcodes.INVOKESTATIC, ta47, "legacyHurtEnemy",
                    "(Lnet/minecraft/world/item/Item;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;)Z", false);
        }
        registerMethod(stackCls49, "hurtEnemy",
                "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/player/Player;)Z",
                Opcodes.INVOKESTATIC, ta47, "itemStackHurtEnemy",
                "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/player/Player;)Z", false);
        registerMethod(stackCls49, "postHurtEnemy",
                "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/player/Player;)V",
                Opcodes.INVOKESTATIC, ta47, "itemStackPostHurtEnemy",
                "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/player/Player;)V", false);

        // v51: AABB.INFINITE was removed in MC 26.x (Vampirism/FactionApi/faunaengine/mowziesmobs renderers).
        registerField("net/minecraft/world/phys/AABB", "INFINITE", "Lnet/minecraft/world/phys/AABB;",
                ent48, "INFINITE", "Lnet/minecraft/world/phys/AABB;");

        // v54: ResourceManager.listResources(String, Predicate) was replaced by ResourceManager$Selector in MC 26.3,
        // and GeckoLibCache.registerReloadListener() ran when mc.getResourceManager() was still null / 6-arg reload().
        String wgResBridge = "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge";
        String cliResBridge = "io/github/mcbridge/shim/mc/LegacyClientShims";
        for (String rmOwner : new String[]{
                "net/minecraft/server/packs/resources/ResourceManager",
                "net/minecraft/server/packs/resources/ReloadableResourceManager",
                "net/minecraft/server/packs/resources/MultiPackResourceManager",
                "net/minecraft/server/packs/resources/CloseableResourceManager"
        }) {
            registerMethod(
                    rmOwner, "listResources",
                    "(Ljava/lang/String;Ljava/util/function/Predicate;)Ljava/util/Map;",
                    Opcodes.INVOKESTATIC, wgResBridge, "listResources",
                    "(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/lang/String;Ljava/util/function/Predicate;)Ljava/util/Map;",
                    false
            );
            registerMethod(
                    rmOwner, "listResourceStacks",
                    "(Ljava/lang/String;Ljava/util/function/Predicate;)Ljava/util/Map;",
                    Opcodes.INVOKESTATIC, wgResBridge, "listResourceStacks",
                    "(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/lang/String;Ljava/util/function/Predicate;)Ljava/util/Map;",
                    false
            );
        }
        registerMethod(
                "software/bernie/geckolib/cache/GeckoLibCache", "registerReloadListener", "()V",
                Opcodes.INVOKESTATIC, cliResBridge, "registerGeckoLibReloadListener", "()V", false
        );
        registerMethod(
                "net/minecraft/world/SimpleContainer", "addListener",
                "(Lnet/minecraft/world/inventory/ContainerListener;)V",
                Opcodes.INVOKESTATIC, wgResBridge, "simpleContainerAddListener",
                "(Lnet/minecraft/world/SimpleContainer;Lnet/minecraft/world/inventory/ContainerListener;)V", false
        );
        registerMethod(
                "net/minecraft/world/SimpleContainer", "removeListener",
                "(Lnet/minecraft/world/inventory/ContainerListener;)V",
                Opcodes.INVOKESTATIC, wgResBridge, "simpleContainerRemoveListener",
                "(Lnet/minecraft/world/SimpleContainer;Lnet/minecraft/world/inventory/ContainerListener;)V", false
        );
        registerField(
                "net/minecraft/world/entity/Entity",
                "ENTITY_COUNTER",
                "Ljava/util/concurrent/atomic/AtomicInteger;",
                ent48,
                "ENTITY_COUNTER",
                "Ljava/util/concurrent/atomic/AtomicInteger;"
        );
        String sdFactoryDesc = "Lio/github/mcbridge/shim/mc/LegacyVanillaTypesBridge$SavedDataFactory;";
        for (String sdOwner : new String[]{
                "net/minecraft/world/level/storage/SavedDataStorage",
                "net/minecraft/world/level/storage/DimensionDataStorage"
        }) {
            registerMethod(
                    sdOwner, "computeIfAbsent",
                    "(" + sdFactoryDesc + "Ljava/lang/String;)Lnet/minecraft/world/level/saveddata/SavedData;",
                    Opcodes.INVOKESTATIC, wgResBridge, "savedDataComputeIfAbsent",
                    "(Lnet/minecraft/world/level/storage/SavedDataStorage;" + sdFactoryDesc + "Ljava/lang/String;)Lnet/minecraft/world/level/saveddata/SavedData;",
                    false
            );
            registerMethod(
                    sdOwner, "get",
                    "(" + sdFactoryDesc + "Ljava/lang/String;)Lnet/minecraft/world/level/saveddata/SavedData;",
                    Opcodes.INVOKESTATIC, wgResBridge, "savedDataGet",
                    "(Lnet/minecraft/world/level/storage/SavedDataStorage;" + sdFactoryDesc + "Ljava/lang/String;)Lnet/minecraft/world/level/saveddata/SavedData;",
                    false
            );
        }

        // v57: Book of Dragons & FaunaEngine texture, camera, entity/player interaction, brain, biome, container, and NBT shims.
        String tmCls = "net/minecraft/client/renderer/texture/TextureManager";
        registerMethod(
                tmCls, "register",
                "(Ljava/lang/String;Lnet/minecraft/client/renderer/texture/DynamicTexture;)Lnet/minecraft/resources/Identifier;",
                Opcodes.INVOKESTATIC, cliResBridge, "registerDynamicTexture",
                "(Lnet/minecraft/client/renderer/texture/TextureManager;Ljava/lang/String;Lnet/minecraft/client/renderer/texture/DynamicTexture;)Lnet/minecraft/resources/Identifier;",
                false
        );
        registerMethod(
                tmCls, "getTexture",
                "(Lnet/minecraft/resources/Identifier;Lnet/minecraft/client/renderer/texture/AbstractTexture;)Lnet/minecraft/client/renderer/texture/AbstractTexture;",
                Opcodes.INVOKESTATIC, cliResBridge, "getTextureOrDefault",
                "(Lnet/minecraft/client/renderer/texture/TextureManager;Lnet/minecraft/resources/Identifier;Lnet/minecraft/client/renderer/texture/AbstractTexture;)Lnet/minecraft/client/renderer/texture/AbstractTexture;",
                false
        );
        String camCls = "net/minecraft/client/Camera";
        registerMethod(
                camCls, "getEntity", "()Lnet/minecraft/world/entity/Entity;",
                Opcodes.INVOKEVIRTUAL, camCls, "entity", "()Lnet/minecraft/world/entity/Entity;", false
        );
        registerMethod(
                camCls, "getLeftVector", "()Lorg/joml/Vector3f;",
                Opcodes.INVOKESTATIC, cliResBridge, "cameraGetLeftVector", "(Lnet/minecraft/client/Camera;)Lorg/joml/Vector3f;", false
        );
        registerMethod(
                camCls, "getLookVector", "()Lorg/joml/Vector3f;",
                Opcodes.INVOKESTATIC, cliResBridge, "cameraGetLookVector", "(Lnet/minecraft/client/Camera;)Lorg/joml/Vector3f;", false
        );
        registerMethod(
                camCls, "getUpVector", "()Lorg/joml/Vector3f;",
                Opcodes.INVOKESTATIC, cliResBridge, "cameraGetUpVector", "(Lnet/minecraft/client/Camera;)Lorg/joml/Vector3f;", false
        );
        registerMethod(
                "net/minecraft/client/Minecraft", "renderNames", "()Z",
                Opcodes.INVOKESTATIC, cliResBridge, "minecraftRenderNames", "()Z", false
        );
        registerMethod(
                "net/minecraft/client/Minecraft", "tell", "(Ljava/lang/Runnable;)V",
                Opcodes.INVOKESTATIC, cliResBridge, "minecraftTell", "(Lnet/minecraft/client/Minecraft;Ljava/lang/Runnable;)V", false
        );
        registerMethod(
                "net/minecraft/client/resources/language/I18n", "exists", "(Ljava/lang/String;)Z",
                Opcodes.INVOKESTATIC, cliResBridge, "i18nExists", "(Ljava/lang/String;)Z", false
        );
        registerMethod(
                "net/minecraft/sounds/SoundEvent", "getLocation", "()Lnet/minecraft/resources/Identifier;",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/sounds/SoundEvent", "location", "()Lnet/minecraft/resources/Identifier;", false
        );
        registerMethod(
                "net/minecraft/server/level/ServerChunkCache", "broadcastAndSend",
                "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/protocol/Packet;)V",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/server/level/ServerChunkCache", "sendToTrackingPlayersAndSelf",
                "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/protocol/Packet;)V", false
        );
        registerMethod(
                "net/minecraft/world/level/PathNavigationRegion", "getMinBuildHeight", "()I",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/PathNavigationRegion", "getMinY", "()I", false
        );
        registerMethod(
                "net/minecraft/nbt/LongTag", "getAsLong", "()J",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/nbt/LongTag", "longValue", "()J", false
        );
        for (String entOwnerV57 : new String[]{
                "net/minecraft/world/entity/Entity",
                "net/minecraft/world/entity/LivingEntity",
                "net/minecraft/world/entity/Mob",
                "net/minecraft/world/entity/PathfinderMob",
                "net/minecraft/world/entity/AgeableMob",
                "net/minecraft/world/entity/animal/Animal",
                "net/minecraft/world/entity/TamableAnimal",
                "net/minecraft/world/entity/player/Player",
                capBridgeV20 + "$PartEntity"
        }) {
            registerMethod(
                    entOwnerV57, "lerpTo", "(DDDFFI)V",
                    Opcodes.INVOKESTATIC, ent48, "lerpEntityTo", "(Lnet/minecraft/world/entity/Entity;DDDFFI)V", false
            );
            registerMethod(
                    entOwnerV57, "lerpTargetXRot", "()F",
                    Opcodes.INVOKESTATIC, ent48, "lerpTargetXRot", "(Lnet/minecraft/world/entity/Entity;)F", false
            );
            registerMethod(
                    entOwnerV57, "lerpTargetYRot", "()F",
                    Opcodes.INVOKESTATIC, ent48, "lerpTargetYRot", "(Lnet/minecraft/world/entity/Entity;)F", false
            );
            registerMethod(
                    entOwnerV57, "interact",
                    "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
                    Opcodes.INVOKESTATIC, ent48, "interactEntity",
                    "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
                    false
            );
            registerMethod(
                    entOwnerV57, "interactAt",
                    "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
                    Opcodes.INVOKESTATIC, ent48, "interactEntityAt",
                    "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
                    false
            );
            registerMethod(
                    entOwnerV57, "isMultipartEntity", "()Z",
                    Opcodes.INVOKESTATIC, ent48, "isMultipartEntity", "(Lnet/minecraft/world/entity/Entity;)Z", false
            );
            registerMethod(
                    entOwnerV57, "getParts", "()[L" + capBridgeV20 + "$PartEntity;",
                    Opcodes.INVOKESTATIC, ent48, "getEntityParts",
                    "(Lnet/minecraft/world/entity/Entity;)[L" + capBridgeV20 + "$PartEntity;", false
            );
        }
        for (String plOwnerV57 : new String[]{
                "net/minecraft/world/entity/player/Player",
                "net/minecraft/server/level/ServerPlayer",
                "net/minecraft/client/player/AbstractClientPlayer",
                "net/minecraft/client/player/LocalPlayer"
        }) {
            registerMethod(
                    plOwnerV57, "interactOn",
                    "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
                    Opcodes.INVOKESTATIC, ent48, "playerInteractOn",
                    "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
                    false
            );
            registerMethod(
                    plOwnerV57, "getShoulderEntityLeft", "()Lnet/minecraft/nbt/CompoundTag;",
                    Opcodes.INVOKESTATIC, ent48, "getShoulderEntityLeft",
                    "(Lnet/minecraft/world/entity/player/Player;)Lnet/minecraft/nbt/CompoundTag;", false
            );
            registerMethod(
                    plOwnerV57, "hasPermissions", "(I)Z",
                    Opcodes.INVOKESTATIC, ent48, "playerHasPermissions",
                    "(Lnet/minecraft/world/entity/player/Player;I)Z", false
            );
        }
        registerMethod(
                "net/minecraft/world/entity/EntityType", "loadEntityRecursive",
                "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/level/Level;Ljava/util/function/Function;)Lnet/minecraft/world/entity/Entity;",
                Opcodes.INVOKESTATIC, ent48, "loadEntityRecursiveLegacy",
                "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/level/Level;Ljava/util/function/Function;)Lnet/minecraft/world/entity/Entity;",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/EntityType", "loadEntityRecursive",
                "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/EntitySpawnReason;Lnet/minecraft/world/entity/EntityProcessor;)Lnet/minecraft/world/entity/Entity;",
                Opcodes.INVOKESTATIC, ent48, "loadEntityRecursiveWithReason",
                "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/EntitySpawnReason;Lnet/minecraft/world/entity/EntityProcessor;)Lnet/minecraft/world/entity/Entity;",
                false
        );
        registerMethod(
                "net/minecraft/world/entity/ai/Brain", "provider",
                "(Ljava/util/Collection;Ljava/util/Collection;)Lnet/minecraft/world/entity/ai/Brain$Provider;",
                Opcodes.INVOKESTATIC, ent48, "brainProvider",
                "(Ljava/util/Collection;Ljava/util/Collection;)Lnet/minecraft/world/entity/ai/Brain$Provider;",
                false
        );
        for (String ctrOwner : new String[]{
                "net/minecraft/world/Container",
                "net/minecraft/world/SimpleContainer"
        }) {
            registerMethod(
                    ctrOwner, "startOpen", "(Lnet/minecraft/world/entity/player/Player;)V",
                    Opcodes.INVOKESTATIC, ent48, "containerStartOpen",
                    "(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/player/Player;)V", false
            );
            registerMethod(
                    ctrOwner, "stopOpen", "(Lnet/minecraft/world/entity/player/Player;)V",
                    Opcodes.INVOKESTATIC, ent48, "containerStopOpen",
                    "(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/player/Player;)V", false
            );
        }
        for (String srvOwner : new String[]{
                "net/minecraft/server/MinecraftServer",
                "net/minecraft/server/dedicated/DedicatedServer",
                "net/minecraft/client/server/IntegratedServer"
        }) {
            registerMethod(
                    srvOwner, "isPvpAllowed", "()Z",
                    Opcodes.INVOKESTATIC, ent48, "isServerPvpAllowed", "(Lnet/minecraft/server/MinecraftServer;)Z", false
            );
        }
        String biomeCls = "net/minecraft/world/level/biome/Biome";
        registerMethod(
                biomeCls, "coldEnoughToSnow", "(Lnet/minecraft/core/BlockPos;)Z",
                Opcodes.INVOKESTATIC, ent48, "biomeColdEnoughToSnow",
                "(Lnet/minecraft/world/level/biome/Biome;Lnet/minecraft/core/BlockPos;)Z", false
        );
        registerMethod(
                biomeCls, "getPrecipitationAt", "(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;",
                Opcodes.INVOKESTATIC, ent48, "biomeGetPrecipitationAt",
                "(Lnet/minecraft/world/level/biome/Biome;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;", false
        );
        registerMethod(
                "net/minecraft/world/item/component/CustomData", "contains", "(Ljava/lang/String;)Z",
                Opcodes.INVOKESTATIC, ent48, "customDataContains",
                "(Lnet/minecraft/world/item/component/CustomData;Ljava/lang/String;)Z", false
        );
        registerMethod(
                "net/minecraft/world/InteractionResult", "shouldSwing", "()Z",
                Opcodes.INVOKESTATIC, "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge", "interactionShouldSwing",
                "(Lnet/minecraft/world/InteractionResult;)Z", false
        );

        // v58: Mowzie's Mobs NBT UUID/BlockPos, FriendlyByteBuf Vec3, ServerChunkCache.broadcast, EntityRenderDispatcher, FluidType, Item, MobEffectInstance shims.
        String nbtUtilsCls = "net/minecraft/nbt/NbtUtils";
        registerMethod(
                nbtUtilsCls, "createUUID", "(Ljava/util/UUID;)Lnet/minecraft/nbt/IntArrayTag;",
                Opcodes.INVOKESTATIC, ent48, "nbtCreateUuid", "(Ljava/util/UUID;)Lnet/minecraft/nbt/IntArrayTag;", false
        );
        registerMethod(
                nbtUtilsCls, "loadUUID", "(Lnet/minecraft/nbt/Tag;)Ljava/util/UUID;",
                Opcodes.INVOKESTATIC, ent48, "nbtLoadUuid", "(Lnet/minecraft/nbt/Tag;)Ljava/util/UUID;", false
        );
        registerMethod(
                nbtUtilsCls, "writeBlockPos", "(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/nbt/Tag;",
                Opcodes.INVOKESTATIC, ent48, "nbtWriteBlockPos", "(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/nbt/Tag;", false
        );
        registerMethod(
                nbtUtilsCls, "readBlockPos", "(Lnet/minecraft/nbt/CompoundTag;Ljava/lang/String;)Ljava/util/Optional;",
                Opcodes.INVOKESTATIC, ent48, "nbtReadBlockPos",
                "(Lnet/minecraft/nbt/CompoundTag;Ljava/lang/String;)Ljava/util/Optional;", false
        );
        for (String bufCls : new String[]{
                "net/minecraft/network/FriendlyByteBuf",
                "net/minecraft/network/RegistryFriendlyByteBuf"
        }) {
            registerMethod(
                    bufCls, "readVec3", "()Lnet/minecraft/world/phys/Vec3;",
                    Opcodes.INVOKESTATIC, ent48, "readFriendlyBufVec3",
                    "(Lnet/minecraft/network/FriendlyByteBuf;)Lnet/minecraft/world/phys/Vec3;", false
            );
            registerMethod(
                    bufCls, "writeVec3", "(Lnet/minecraft/world/phys/Vec3;)V",
                    Opcodes.INVOKESTATIC, ent48, "writeFriendlyBufVec3",
                    "(Lnet/minecraft/network/FriendlyByteBuf;Lnet/minecraft/world/phys/Vec3;)V", false
            );
        }
        registerMethod(
                "net/minecraft/server/level/ServerChunkCache", "broadcast",
                "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/protocol/Packet;)V",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/server/level/ServerChunkCache", "sendToTrackingPlayers",
                "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/protocol/Packet;)V", false
        );
        String erdClsV58 = "net/minecraft/client/renderer/entity/EntityRenderDispatcher";
        registerMethod(
                erdClsV58, "cameraOrientation", "()Lorg/joml/Quaternionf;",
                Opcodes.INVOKESTATIC, cliResBridge, "entityRenderDispatcherCameraOrientation",
                "(Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;)Lorg/joml/Quaternionf;", false
        );
        registerMethod(
                erdClsV58, "shouldRenderHitBoxes", "()Z",
                Opcodes.INVOKESTATIC, cliResBridge, "entityRenderDispatcherShouldRenderHitBoxes",
                "(Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;)Z", false
        );
        registerMethod(
                tmCls, "bindForSetup", "(Lnet/minecraft/resources/Identifier;)V",
                Opcodes.INVOKESTATIC, cliResBridge, "textureManagerBindForSetup",
                "(Lnet/minecraft/client/renderer/texture/TextureManager;Lnet/minecraft/resources/Identifier;)V", false
        );
        registerMethod(
                "net/minecraft/world/entity/Entity", "canBeCollidedWith", "()Z",
                Opcodes.INVOKESTATIC, ent48, "canBeCollidedWithLegacy", "(Lnet/minecraft/world/entity/Entity;)Z", false
        );
        String fluidTypeDescV58 = "L" + capBridgeV20 + "$FluidType;";
        for (String entV58 : new String[]{
                "net/minecraft/world/entity/Entity",
                "net/minecraft/world/entity/LivingEntity",
                "net/minecraft/world/entity/Mob",
                "net/minecraft/world/entity/PathfinderMob",
                "net/minecraft/world/entity/player/Player",
                "net/minecraft/server/level/ServerPlayer",
                "net/minecraft/client/player/AbstractClientPlayer",
                "net/minecraft/client/player/LocalPlayer"
        }) {
            registerMethod(
                    entV58, "shouldRiderSit", "()Z",
                    Opcodes.INVOKESTATIC, ent48, "shouldRiderSit", "(Lnet/minecraft/world/entity/Entity;)Z", false
            );
            registerMethod(
                    entV58, "canSwimInFluidType", "(" + fluidTypeDescV58 + ")Z",
                    Opcodes.INVOKESTATIC, ent48, "canSwimInFluidType",
                    "(Lnet/minecraft/world/entity/Entity;" + fluidTypeDescV58 + ")Z", false
            );
        }
        for (String plV58 : new String[]{
                "net/minecraft/world/entity/player/Player",
                "net/minecraft/server/level/ServerPlayer",
                "net/minecraft/client/player/AbstractClientPlayer",
                "net/minecraft/client/player/LocalPlayer"
        }) {
            registerMethod(
                    plV58, "disableShield", "()V",
                    Opcodes.INVOKESTATIC, ent48, "playerDisableShield",
                    "(Lnet/minecraft/world/entity/player/Player;)V", false
            );
        }
        registerMethod(
                "net/minecraft/world/entity/ai/util/GoalUtils", "mobRestricted",
                "(Lnet/minecraft/world/entity/PathfinderMob;I)Z",
                Opcodes.INVOKESTATIC, ent48, "goalUtilsMobRestricted",
                "(Lnet/minecraft/world/entity/PathfinderMob;I)Z", false
        );
        registerMethod(
                "net/minecraft/world/entity/ai/util/RandomPos", "generateRandomPosTowardDirection",
                "(Lnet/minecraft/world/entity/PathfinderMob;ILnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;",
                Opcodes.INVOKESTATIC, ent48, "randomPosTowardDirection",
                "(Lnet/minecraft/world/entity/PathfinderMob;ILnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;",
                false
        );
        registerMethod(
                "net/minecraft/world/item/Item", "releaseUsing",
                "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;I)V",
                Opcodes.INVOKESTATIC, ent48, "itemReleaseUsingVoid",
                "(Lnet/minecraft/world/item/Item;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;I)V",
                false
        );
        registerMethod(
                "net/minecraft/world/item/ItemStack", "parse",
                "(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/Tag;)Ljava/util/Optional;",
                Opcodes.INVOKESTATIC, ent48, "itemStackParseOptional",
                "(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/Tag;)Ljava/util/Optional;", false
        );
        String mobEffInstClsV58 = "net/minecraft/world/effect/MobEffectInstance";
        registerMethod(
                mobEffInstClsV58, "save", "()Lnet/minecraft/nbt/Tag;",
                Opcodes.INVOKESTATIC, ent48, "mobEffectInstanceSave",
                "(Lnet/minecraft/world/effect/MobEffectInstance;)Lnet/minecraft/nbt/Tag;", false
        );
        registerMethod(
                mobEffInstClsV58, "load", "(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/effect/MobEffectInstance;",
                Opcodes.INVOKESTATIC, ent48, "mobEffectInstanceLoad",
                "(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/effect/MobEffectInstance;", false
        );
        registerMethod(
                "net/minecraft/world/level/material/FluidState", "getFluidType", "()" + fluidTypeDescV58,
                Opcodes.INVOKESTATIC, ent48, "fluidStateGetFluidType",
                "(Lnet/minecraft/world/level/material/FluidState;)" + fluidTypeDescV58, false
        );

        String vfFmtDescV59 = "Lcom/mojang/renderpearl/api/vertex/VertexFormat;";
        registerField(
                "com/mojang/blaze3d/vertex/DefaultVertexFormat", "NEW_ENTITY", vfFmtDescV59,
                "com/mojang/blaze3d/vertex/DefaultVertexFormat", "ENTITY", vfFmtDescV59
        );
        registerField(
                "com/mojang/blaze3d/vertex/DefaultVertexFormat", "POSITION_COLOR_TEX", vfFmtDescV59,
                "com/mojang/blaze3d/vertex/DefaultVertexFormat", "POSITION_TEX_COLOR", vfFmtDescV59
        );
        registerConstructorFactory(
                "com/mojang/blaze3d/vertex/BufferBuilder", "(I)V",
                "io/github/mcbridge/shim/mc/LegacyClientShims", "createLegacyBufferBuilder",
                "(I)Lcom/mojang/blaze3d/vertex/BufferBuilder;"
        );

        String cs60 = "io/github/mcbridge/shim/mc/LegacyClientShims";
        registerConstructorFactory(
                "net/minecraft/client/model/animal/chicken/ChickenModel",
                "(Lnet/minecraft/client/model/geom/ModelPart;)V",
                cs60,
                "createChickenModel",
                "(Lnet/minecraft/client/model/geom/ModelPart;)Lnet/minecraft/client/model/animal/chicken/ChickenModel;"
        );
        registerConstructorFactory(
                "net/minecraft/client/renderer/entity/layers/HumanoidArmorLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/resources/model/ModelManager;)V",
                cs60,
                "createLegacyHumanoidArmorLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/resources/model/ModelManager;)Lnet/minecraft/client/renderer/entity/layers/HumanoidArmorLayer;"
        );
        registerMethod(
                "net/minecraft/client/model/geom/ModelPart",
                "getChild",
                "(Ljava/lang/String;)Lnet/minecraft/client/model/geom/ModelPart;",
                Opcodes.INVOKESTATIC,
                cs60,
                "getModelPartChild",
                "(Lnet/minecraft/client/model/geom/ModelPart;Ljava/lang/String;)Lnet/minecraft/client/model/geom/ModelPart;",
                false
        );

        registerMethod(
                "net/minecraft/world/entity/LivingEntity",
                "canAttack",
                "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;)Z",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/mc/LegacyEntityBridge",
                "livingEntityCanAttack",
                "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;)Z",
                false
        );
        registerMethod(
                "com/mojang/blaze3d/systems/RenderSystem",
                "setShaderTexture",
                "(II)V",
                Opcodes.INVOKESTATIC,
                cs60,
                "rsSetShaderTexture",
                "(II)V",
                false
        );
        registerConstructorFactory(
                "net/minecraft/client/renderer/entity/layers/CapeLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;)V",
                cs60,
                "createLegacyCapeLayer",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;)Lnet/minecraft/client/renderer/entity/layers/CapeLayer;"
        );

        String eb64 = "io/github/mcbridge/shim/mc/LegacyEntityBridge";
        String nm64 = "net/minecraft/world/entity/NeutralMob";
        registerMethod(
                nm64, "isAngryAt", "(Lnet/minecraft/world/entity/LivingEntity;)Z",
                Opcodes.INVOKESTATIC, eb64, "neutralIsAngryAt",
                "(Lnet/minecraft/world/entity/NeutralMob;Lnet/minecraft/world/entity/LivingEntity;)Z", false
        );
        registerMethod(
                nm64, "isAngryAtAllPlayers", "(Lnet/minecraft/world/level/Level;)Z",
                Opcodes.INVOKESTATIC, eb64, "neutralIsAngryAtAllPlayers",
                "(Lnet/minecraft/world/entity/NeutralMob;Lnet/minecraft/world/level/Level;)Z", false
        );
        registerMethod(
                nm64, "playerDied", "(Lnet/minecraft/world/entity/player/Player;)V",
                Opcodes.INVOKESTATIC, eb64, "neutralPlayerDied",
                "(Lnet/minecraft/world/entity/NeutralMob;Lnet/minecraft/world/entity/player/Player;)V", false
        );
        registerMethod(
                nm64, "addPersistentAngerSaveData", "(Lnet/minecraft/nbt/CompoundTag;)V",
                Opcodes.INVOKESTATIC, eb64, "neutralAddAngerSaveData",
                "(Lnet/minecraft/world/entity/NeutralMob;Lnet/minecraft/nbt/CompoundTag;)V", false
        );
        registerMethod(
                nm64, "readPersistentAngerSaveData", "(Lnet/minecraft/world/level/Level;Lnet/minecraft/nbt/CompoundTag;)V",
                Opcodes.INVOKESTATIC, eb64, "neutralReadAngerSaveData",
                "(Lnet/minecraft/world/entity/NeutralMob;Lnet/minecraft/world/level/Level;Lnet/minecraft/nbt/CompoundTag;)V", false
        );
        registerMethod(
                "net/minecraft/world/level/levelgen/structure/Structure",
                "getModifiedStructureSettings",
                "()Lnet/minecraft/world/level/levelgen/structure/Structure$StructureSettings;",
                Opcodes.INVOKESTATIC,
                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge",
                "getModifiedStructureSettings",
                "(Lnet/minecraft/world/level/levelgen/structure/Structure;)Lnet/minecraft/world/level/levelgen/structure/Structure$StructureSettings;",
                false
        );
        registerMethod(
                "net/minecraft/client/model/EntityModel",
                "prepareMobModel",
                "(Lnet/minecraft/world/entity/Entity;FFF)V",
                Opcodes.INVOKESTATIC,
                cs60,
                "invokePrepareMobModel",
                "(Ljava/lang/Object;Lnet/minecraft/world/entity/Entity;FFF)V",
                false
        );
        registerMethod(
                "net/minecraft/client/model/HumanoidModel",
                "prepareMobModel",
                "(Lnet/minecraft/world/entity/LivingEntity;FFF)V",
                Opcodes.INVOKESTATIC,
                cs60,
                "invokePrepareMobModel",
                "(Ljava/lang/Object;Lnet/minecraft/world/entity/LivingEntity;FFF)V",
                false
        );

        String wg65 = "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge";
        String treeCfgDesc65 = "L" + wg65 + "$TreeConfiguration;";
        String trunkPlacerCls65 = "net/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer";
        registerMethod(
                trunkPlacerCls65,
                "placeTrunk",
                "(Lnet/minecraft/world/level/WorldGenLevel;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;ILnet/minecraft/core/BlockPos;" + treeCfgDesc65 + ")Ljava/util/List;",
                Opcodes.INVOKESTATIC,
                wg65,
                "invokePlaceTrunk",
                "(L" + trunkPlacerCls65 + ";Lnet/minecraft/world/level/WorldGenLevel;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;ILnet/minecraft/core/BlockPos;" + treeCfgDesc65 + ")Ljava/util/List;",
                false
        );
        registerMethod(
                trunkPlacerCls65,
                "placeTrunk",
                "(Lnet/minecraft/world/level/LevelSimulatedReader;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;ILnet/minecraft/core/BlockPos;" + treeCfgDesc65 + ")Ljava/util/List;",
                Opcodes.INVOKESTATIC,
                wg65,
                "invokePlaceTrunk",
                "(L" + trunkPlacerCls65 + ";Lnet/minecraft/world/level/LevelSimulatedReader;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;ILnet/minecraft/core/BlockPos;" + treeCfgDesc65 + ")Ljava/util/List;",
                false
        );

        String matRulesCls65 = "net/minecraft/world/level/levelgen/material/MaterialRules";
        String matCondDesc65 = "Lnet/minecraft/world/level/levelgen/material/condition/MaterialCondition;";
        registerMethod(
                matRulesCls65,
                "isBiome",
                "([Lnet/minecraft/resources/ResourceKey;)" + matCondDesc65,
                Opcodes.INVOKESTATIC,
                wg65,
                "materialIsBiome",
                "([Lnet/minecraft/resources/ResourceKey;)" + matCondDesc65,
                false
        );
        registerMethod(
                matRulesCls65,
                "noiseCondition",
                "(Lnet/minecraft/resources/ResourceKey;D)" + matCondDesc65,
                Opcodes.INVOKESTATIC,
                matRulesCls65,
                "noiseCondition2d",
                "(Lnet/minecraft/resources/ResourceKey;D)" + matCondDesc65,
                false
        );
        registerMethod(
                matRulesCls65,
                "noiseCondition",
                "(Lnet/minecraft/resources/ResourceKey;DD)" + matCondDesc65,
                Opcodes.INVOKESTATIC,
                matRulesCls65,
                "noiseCondition2d",
                "(Lnet/minecraft/resources/ResourceKey;DD)" + matCondDesc65,
                false
        );

        // v66: Twilight Forest worldgen bridges (BiomeSource, DensityFunction, Beardifier, Trees, SignText, Processors, EntityType.byString)
        String wg66 = "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge";
        registerMethod(
                "net/minecraft/world/level/biome/BiomeSource",
                "findBiomeHorizontal",
                "(IIIIILjava/util/function/Predicate;Lnet/minecraft/util/RandomSource;ZLnet/minecraft/world/level/biome/Climate$Sampler;)Lcom/mojang/datafixers/util/Pair;",
                Opcodes.INVOKESTATIC, wg66, "findBiomeHorizontal",
                "(Lnet/minecraft/world/level/biome/BiomeSource;IIIIILjava/util/function/Predicate;Lnet/minecraft/util/RandomSource;ZLnet/minecraft/world/level/biome/Climate$Sampler;)Lcom/mojang/datafixers/util/Pair;",
                false
        );
        registerMethod(
                "net/minecraft/world/level/biome/BiomeSource",
                "findBiomeHorizontal",
                "(IIIILjava/util/function/Predicate;Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/level/biome/Climate$Sampler;)Lcom/mojang/datafixers/util/Pair;",
                Opcodes.INVOKESTATIC, wg66, "findBiomeHorizontal",
                "(Lnet/minecraft/world/level/biome/BiomeSource;IIIILjava/util/function/Predicate;Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/level/biome/Climate$Sampler;)Lcom/mojang/datafixers/util/Pair;",
                false
        );

        String dfCls66 = "net/minecraft/world/level/levelgen/densityfunction/DensityFunction";
        String dfsCls66 = "net/minecraft/world/level/levelgen/densityfunction/DensityFunctions";
        registerMethod(dfsCls66, "constant", "(D)L" + dfCls66 + ";",
                Opcodes.INVOKESTATIC, wg66, "densityConstant", "(D)L" + dfCls66 + ";", false);
        registerMethod(dfsCls66, "yClampedGradient", "(IIDD)L" + dfCls66 + ";",
                Opcodes.INVOKESTATIC, wg66, "densityYClampedGradient", "(IIDD)L" + dfCls66 + ";", false);
        registerMethod(dfCls66, "minValue", "()D",
                Opcodes.INVOKESTATIC, wg66, "densityMinValue", "(L" + dfCls66 + ";)D", false);
        registerMethod(dfCls66, "maxValue", "()D",
                Opcodes.INVOKESTATIC, wg66, "densityMaxValue", "(L" + dfCls66 + ";)D", false);
        registerMethod(dfCls66, "mapAll", "(L" + wg66 + "$DensityVisitor;)L" + dfCls66 + ";",
                Opcodes.INVOKESTATIC, wg66, "densityMapAll", "(L" + dfCls66 + ";L" + wg66 + "$DensityVisitor;)L" + dfCls66 + ";", false);

        registerMethod("net/minecraft/world/level/levelgen/Beardifier", "getBeardContribution", "(IIII)D",
                Opcodes.INVOKESTATIC, wg66, "beardifierGetBeardContribution", "(IIII)D", false);
        registerMethod("net/minecraft/world/level/levelgen/Beardifier", "getBuryContribution", "(DDD)D",
                Opcodes.INVOKESTATIC, wg66, "beardifierGetBuryContribution", "(DDD)D", false);

        registerMethod("net/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer$FoliageAttachment",
                "radiusOffset", "()I",
                Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer$FoliageAttachment",
                "radiusOffsetXZ", "()I", false);

        String foliageCls66 = "net/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer";
        String foliageSetterDesc66 = "L" + foliageCls66 + "$FoliageSetter;";
        String foliageAttachDesc66 = "L" + foliageCls66 + "$FoliageAttachment;";
        registerMethod(
                foliageCls66, "createFoliage",
                "(Lnet/minecraft/world/level/WorldGenLevel;" + foliageSetterDesc66 + "Lnet/minecraft/util/RandomSource;" + treeCfgDesc65 + "I" + foliageAttachDesc66 + "II)V",
                Opcodes.INVOKESTATIC, wg66, "invokeCreateFoliage",
                "(L" + foliageCls66 + ";Lnet/minecraft/world/level/WorldGenLevel;" + foliageSetterDesc66 + "Lnet/minecraft/util/RandomSource;" + treeCfgDesc65 + "I" + foliageAttachDesc66 + "II)V",
                false
        );
        registerMethod(
                foliageCls66, "createFoliage",
                "(Lnet/minecraft/world/level/LevelSimulatedReader;" + foliageSetterDesc66 + "Lnet/minecraft/util/RandomSource;" + treeCfgDesc65 + "I" + foliageAttachDesc66 + "II)V",
                Opcodes.INVOKESTATIC, wg66, "invokeCreateFoliage",
                "(L" + foliageCls66 + ";Lnet/minecraft/world/level/LevelSimulatedReader;" + foliageSetterDesc66 + "Lnet/minecraft/util/RandomSource;" + treeCfgDesc65 + "I" + foliageAttachDesc66 + "II)V",
                false
        );
        registerMethod(
                foliageCls66, "foliageHeight",
                "(Lnet/minecraft/util/RandomSource;I" + treeCfgDesc65 + ")I",
                Opcodes.INVOKESTATIC, wg66, "invokeFoliageHeight",
                "(L" + foliageCls66 + ";Lnet/minecraft/util/RandomSource;I" + treeCfgDesc65 + ")I",
                false
        );

        String rootCls66 = "net/minecraft/world/level/levelgen/feature/rootplacers/RootPlacer";
        registerMethod(
                rootCls66, "placeRoots",
                "(Lnet/minecraft/world/level/WorldGenLevel;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;" + treeCfgDesc65 + ")Z",
                Opcodes.INVOKESTATIC, wg66, "invokePlaceRoots",
                "(L" + rootCls66 + ";Lnet/minecraft/world/level/WorldGenLevel;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;" + treeCfgDesc65 + ")Z",
                false
        );
        registerMethod(
                rootCls66, "placeRoots",
                "(Lnet/minecraft/world/level/LevelSimulatedReader;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;" + treeCfgDesc65 + ")Z",
                Opcodes.INVOKESTATIC, wg66, "invokePlaceRoots",
                "(L" + rootCls66 + ";Lnet/minecraft/world/level/LevelSimulatedReader;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;" + treeCfgDesc65 + ")Z",
                false
        );

        registerMethod("net/minecraft/world/entity/EntityType", "byString", "(Ljava/lang/String;)Ljava/util/Optional;",
                Opcodes.INVOKESTATIC, wg66, "entityTypeByString", "(Ljava/lang/String;)Ljava/util/Optional;", false);
        registerMethod("net/minecraft/world/level/block/entity/SignText", "setMessage",
                "(ILnet/minecraft/network/chat/Component;)Lnet/minecraft/world/level/block/entity/SignText;",
                Opcodes.INVOKESTATIC, wg66, "signTextSetMessage",
                "(Lnet/minecraft/world/level/block/entity/SignText;ILnet/minecraft/network/chat/Component;)Lnet/minecraft/world/level/block/entity/SignText;",
                false);
        registerMethod("net/minecraft/world/level/levelgen/structure/templatesystem/ProcessorRule", "test",
                "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)Z",
                Opcodes.INVOKESTATIC, wg66, "testProcessorRule",
                "(Lnet/minecraft/world/level/levelgen/structure/templatesystem/ProcessorRule;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)Z",
                false);
        String blockInfoDesc66 = "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate$StructureBlockInfo;";
        registerMethod("net/minecraft/world/level/levelgen/structure/templatesystem/BlockRotProcessor", "processBlock",
                "(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;" + blockInfoDesc66 + blockInfoDesc66 + "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructurePlaceSettings;)" + blockInfoDesc66,
                Opcodes.INVOKESTATIC, wg66, "invokeBlockRotProcessBlock",
                "(Lnet/minecraft/world/level/levelgen/structure/templatesystem/BlockRotProcessor;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;" + blockInfoDesc66 + blockInfoDesc66 + "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructurePlaceSettings;)" + blockInfoDesc66,
                false);

        // v67: Twilight Forest Block.CODEC, Biome.TEMPERATURE_NOISE, BlockState.isEmpty, DisplayInfo getters
        registerField("net/minecraft/world/level/block/Block", "CODEC", "Lcom/mojang/serialization/MapCodec;",
                wg66, "LEGACY_BLOCK_MAP_CODEC", "Lcom/mojang/serialization/MapCodec;");
        registerField("net/minecraft/world/level/biome/Biome", "TEMPERATURE_NOISE", "L" + wg66 + "$PerlinSimplexNoise;",
                wg66, "BIOME_TEMPERATURE_NOISE", "L" + wg66 + "$PerlinSimplexNoise;");
        for (String stateOwner67 : new String[]{
                "net/minecraft/world/level/block/state/BlockState",
                "net/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase"
        }) {
            registerMethod(stateOwner67, "isEmpty", "()Z",
                    Opcodes.INVOKEVIRTUAL, stateOwner67, "isAir", "()Z", false);
        }
        String disp67 = "net/minecraft/advancements/DisplayInfo";
        registerMethod(disp67, "getIcon", "()Lnet/minecraft/world/item/ItemStackTemplate;",
                Opcodes.INVOKEVIRTUAL, disp67, "icon", "()Lnet/minecraft/world/item/ItemStackTemplate;", false);
        registerMethod(disp67, "getTitle", "()Lnet/minecraft/network/chat/Component;",
                Opcodes.INVOKEVIRTUAL, disp67, "title", "()Lnet/minecraft/network/chat/Component;", false);
        registerMethod(disp67, "getDescription", "()Lnet/minecraft/network/chat/Component;",
                Opcodes.INVOKEVIRTUAL, disp67, "description", "()Lnet/minecraft/network/chat/Component;", false);

        // ===================== v73: FORGE 1.19.4 / CANDYLANDS COMPAT =====================
        String mcPkg = "io/github/mcbridge/shim/mc/";
        String forgePkg = "io/github/mcbridge/shim/forge/";
        String wg73 = mcPkg + "LegacyWorldgenAndDataBridge";
        String ent73 = mcPkg + "LegacyEntityBridge";
        String cli73 = mcPkg + "LegacyClientShims";
        String modBus73 = forgePkg + "LegacyModBusEventsBridge";
        String cliEv73 = forgePkg + "LegacyClientEventsBridge";
        String gpEv73 = forgePkg + "LegacyGameplayEventsBridge";
        String cap73 = forgePkg + "LegacyCapabilitiesAndRegistryBridge";

        // Pre-1.20 Materials, Feature classes & Moved 1.19.4 Entity Models
        registerClass("net/minecraft/world/level/material/Material", wg73 + "$LegacyMaterial");
        registerClass("net/minecraft/world/level/material/MaterialColor", wg73 + "$LegacyMaterialColor");
        registerClass("net/minecraft/world/level/levelgen/feature/RandomPatchFeature", wg73 + "$LegacyRandomPatchFeature");
        registerClass("net/minecraft/world/level/levelgen/feature/configurations/BlockPileConfiguration", wg73 + "$BlockPileConfiguration");
        registerClass("net/minecraft/client/model/CodModel", "net/minecraft/client/model/animal/fish/CodModel");
        registerClass("net/minecraft/client/model/CowModel", "net/minecraft/client/model/animal/cow/CowModel");
        registerClass("net/minecraft/client/model/CreeperModel", "net/minecraft/client/model/monster/creeper/CreeperModel");
        registerClass("net/minecraft/client/model/OcelotModel", "net/minecraft/client/model/animal/feline/AdultOcelotModel");
        registerClass("net/minecraft/client/model/WitchModel", "net/minecraft/client/model/monster/witch/WitchModel");

        // Forge 1.19.x Events, Fluids, SoundTypes, PlantType & Inventory Wrappers
        registerClass("net/minecraftforge/event/CreativeModeTabEvent", modBus73 + "$CreativeModeTabEvent");
        registerClass("net/minecraftforge/event/CreativeModeTabEvent$Register", modBus73 + "$CreativeModeTabEvent$Register");
        registerClass("net/minecraftforge/event/CreativeModeTabEvent$BuildContents", modBus73 + "$CreativeModeTabEvent$BuildContents");
        registerClass("net/minecraftforge/client/event/RegisterDimensionSpecialEffectsEvent", cliEv73 + "$RegisterDimensionSpecialEffectsEvent");
        registerClass("net/minecraftforge/client/event/EntityRenderersEvent", cliEv73 + "$EntityRenderersEvent");
        registerClass("net/minecraftforge/fluids/ForgeFlowingFluid", cap73 + "$BaseFlowingFluid");
        registerClass("net/minecraftforge/fluids/ForgeFlowingFluid$Source", cap73 + "$BaseFlowingFluid$Source");
        registerClass("net/minecraftforge/fluids/ForgeFlowingFluid$Flowing", cap73 + "$BaseFlowingFluid$Flowing");
        registerClass("net/minecraftforge/fluids/ForgeFlowingFluid$Properties", cap73 + "$BaseFlowingFluid$Properties");
        registerClass("net/minecraftforge/common/util/ForgeSoundType", cap73 + "$DeferredSoundType");
        registerClass("net/minecraftforge/common/PlantType", cap73 + "$PlantType");
        registerClass("net/minecraftforge/event/entity/item/ItemTossEvent", gpEv73 + "$ItemTossEvent");
        registerClass("net/minecraftforge/items/wrapper/EntityArmorInvWrapper", cap73 + "$EntityArmorInvWrapper");
        registerClass("net/minecraftforge/items/wrapper/EntityHandsInvWrapper", cap73 + "$EntityHandsInvWrapper");

        // Legacy 1.19.4 CreativeModeTabs fields typed as CreativeModeTab instead of ResourceKey
        registerField("net/minecraft/world/item/CreativeModeTabs", "SPAWN_EGGS",
                "Lnet/minecraft/world/item/CreativeModeTab;",
                wg73, "CREATIVE_MODE_TAB_SPAWN_EGGS", "Lnet/minecraft/world/item/CreativeModeTab;");
        registerField("net/minecraft/world/item/CreativeModeTabs", "TOOLS_AND_UTILITIES",
                "Lnet/minecraft/world/item/CreativeModeTab;",
                wg73, "CREATIVE_MODE_TAB_TOOLS_AND_UTILITIES", "Lnet/minecraft/world/item/CreativeModeTab;");

        // BlockBehaviour$Properties.of(Material [, MaterialColor | DyeColor])
        String propsCls73 = "net/minecraft/world/level/block/state/BlockBehaviour$Properties";
        String propsDesc73 = "L" + propsCls73 + ";";
        String matDesc73 = "L" + wg73 + "$LegacyMaterial;";
        String matColorDesc73 = "L" + wg73 + "$LegacyMaterialColor;";
        for (String ofName : new String[]{"of", "m_60939_"}) {
            registerMethod(propsCls73, ofName, "(" + matDesc73 + ")" + propsDesc73,
                    Opcodes.INVOKESTATIC, wg73, "blockPropertiesOf", "(" + matDesc73 + ")" + propsDesc73, false);
        }
        for (String ofName : new String[]{"of", "m_60944_"}) {
            registerMethod(propsCls73, ofName, "(" + matDesc73 + matColorDesc73 + ")" + propsDesc73,
                    Opcodes.INVOKESTATIC, wg73, "blockPropertiesOf", "(" + matDesc73 + matColorDesc73 + ")" + propsDesc73, false);
        }
        registerMethod(propsCls73, "of", "(" + matDesc73 + "Lnet/minecraft/world/item/DyeColor;)" + propsDesc73,
                Opcodes.INVOKESTATIC, wg73, "blockPropertiesOf", "(" + matDesc73 + "Lnet/minecraft/world/item/DyeColor;)" + propsDesc73, false);

        // BlockState.getMaterial() / m_60767_()
        for (String stateOwner73 : new String[]{
                "net/minecraft/world/level/block/state/BlockState",
                "net/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase"
        }) {
            for (String mName : new String[]{"getMaterial", "m_60767_"}) {
                registerMethod(stateOwner73, mName, "()" + matDesc73,
                        Opcodes.INVOKESTATIC, wg73, "blockStateGetMaterial",
                        "(Lnet/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase;)" + matDesc73, false);
            }
        }

        // Legacy Block.m_7381_(BlockState, LootContext$Builder)List (1.19.4 getDrops)
        String legacyDropsDesc73 = "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/storage/loot/LootContext$Builder;)Ljava/util/List;";
        for (String blockOwner73 : new String[]{
                "net/minecraft/world/level/block/Block",
                "net/minecraft/world/level/block/state/BlockBehaviour",
                "net/minecraft/world/level/block/SlabBlock",
                "net/minecraft/world/level/block/WallBlock",
                "net/minecraft/world/level/block/FenceBlock",
                "net/minecraft/world/level/block/FallingBlock",
                "net/minecraft/world/level/block/IronBarsBlock",
                "net/minecraft/world/level/block/DoublePlantBlock",
                wg73 + "$LegacyButtonBlock",
                wg73 + "$LegacyDoorBlock",
                wg73 + "$LegacyFenceGateBlock",
                wg73 + "$LegacyFlowerBlock",
                wg73 + "$LegacyPressurePlateBlock",
                wg73 + "$LegacyStairBlock",
                wg73 + "$LegacyTrapDoorBlock"
        }) {
            registerMethod(blockOwner73, "m_7381_", legacyDropsDesc73,
                    Opcodes.INVOKESTATIC, wg73, "legacyBlockGetDrops",
                    "(Ljava/lang/Object;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/storage/loot/LootContext$Builder;)Ljava/util/List;", false);
        }

        // LiquidBlock(Supplier<FlowingFluid>, Properties) constructor factory (for direct NEW instantiations)
        registerConstructorFactory(
                "net/minecraft/world/level/block/LiquidBlock",
                "(Ljava/util/function/Supplier;" + propsDesc73 + ")V",
                wg73, "createLiquidBlock",
                "(Ljava/util/function/Supplier;" + propsDesc73 + ")Lnet/minecraft/world/level/block/LiquidBlock;"
        );

        // CommandSourceStack 9-arg ctor, Commands.performPrefixedCommand(...)I, ClientboundUpdateMobEffectPacket 2-arg ctor, EnchantmentHelper.hasVanishingCurse
        registerConstructorFactory(
                "net/minecraft/commands/CommandSourceStack",
                "(Lnet/minecraft/commands/CommandSource;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec2;Lnet/minecraft/server/level/ServerLevel;ILjava/lang/String;Lnet/minecraft/network/chat/Component;Lnet/minecraft/server/MinecraftServer;Lnet/minecraft/world/entity/Entity;)V",
                ent73, "createCommandSourceStack",
                "(Lnet/minecraft/commands/CommandSource;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec2;Lnet/minecraft/server/level/ServerLevel;ILjava/lang/String;Lnet/minecraft/network/chat/Component;Lnet/minecraft/server/MinecraftServer;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/commands/CommandSourceStack;"
        );
        registerMethod("net/minecraft/commands/Commands", "performPrefixedCommand",
                "(Lnet/minecraft/commands/CommandSourceStack;Ljava/lang/String;)I",
                Opcodes.INVOKESTATIC, ent73, "performPrefixedCommand",
                "(Lnet/minecraft/commands/Commands;Lnet/minecraft/commands/CommandSourceStack;Ljava/lang/String;)I", false);
        registerConstructorFactory(
                "net/minecraft/network/protocol/game/ClientboundUpdateMobEffectPacket",
                "(ILnet/minecraft/world/effect/MobEffectInstance;)V",
                ent73, "createUpdateMobEffectPacket",
                "(ILnet/minecraft/world/effect/MobEffectInstance;)Lnet/minecraft/network/protocol/game/ClientboundUpdateMobEffectPacket;"
        );
        registerMethod("net/minecraft/world/item/enchantment/EnchantmentHelper", "hasVanishingCurse",
                "(Lnet/minecraft/world/item/ItemStack;)Z",
                Opcodes.INVOKESTATIC, ent73, "hasVanishingCurse",
                "(Lnet/minecraft/world/item/ItemStack;)Z", false);

        // ServerAdvancementManager / PlayerAdvancements 1.19.x -> 26.3 AdvancementHolder
        registerMethod("net/minecraft/server/ServerAdvancementManager", "getAdvancement",
                "(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/advancements/Advancement;",
                Opcodes.INVOKESTATIC, wg73, "serverGetAdvancement",
                "(Lnet/minecraft/server/ServerAdvancementManager;Lnet/minecraft/resources/Identifier;)Lnet/minecraft/advancements/Advancement;", false);
        registerMethod("net/minecraft/server/PlayerAdvancements", "getOrStartProgress",
                "(Lnet/minecraft/advancements/Advancement;)Lnet/minecraft/advancements/AdvancementProgress;",
                Opcodes.INVOKESTATIC, wg73, "playerAdvancementsGetOrStartProgress",
                "(Lnet/minecraft/server/PlayerAdvancements;Lnet/minecraft/advancements/Advancement;)Lnet/minecraft/advancements/AdvancementProgress;", false);
        registerMethod("net/minecraft/server/PlayerAdvancements", "award",
                "(Lnet/minecraft/advancements/Advancement;Ljava/lang/String;)Z",
                Opcodes.INVOKESTATIC, wg73, "playerAdvancementsAward",
                "(Lnet/minecraft/server/PlayerAdvancements;Lnet/minecraft/advancements/Advancement;Ljava/lang/String;)Z", false);

        // EnumProperty.getPossibleValues()Collection & LevelData.getGameRules()
        registerMethod("net/minecraft/world/level/block/state/properties/EnumProperty", "getPossibleValues",
                "()Ljava/util/Collection;",
                Opcodes.INVOKESTATIC, wg73, "enumPropertyPossibleValues",
                "(Lnet/minecraft/world/level/block/state/properties/EnumProperty;)Ljava/util/Collection;", false);
        for (String ldOwner73 : new String[]{
                "net/minecraft/world/level/storage/LevelData",
                "net/minecraft/world/level/storage/WritableLevelData",
                "net/minecraft/world/level/storage/ServerLevelData"
        }) {
            registerMethod(ldOwner73, "getGameRules", "()Lnet/minecraft/world/level/gamerules/GameRules;",
                    Opcodes.INVOKESTATIC, wg73, "levelDataGetGameRules",
                    "(Lnet/minecraft/world/level/storage/LevelData;)Lnet/minecraft/world/level/gamerules/GameRules;", false);
        }

        // 1.19.4 Legacy GUI / RenderSystem / Screen / EditBox / ModelPart SRG & signature compat
        String rs73 = "com/mojang/blaze3d/systems/RenderSystem";
        registerMethod(rs73, "m_157429_", "(FFFF)V", Opcodes.INVOKESTATIC, cli73, "renderSystemSetShaderColor", "(FFFF)V", false);
        registerMethod(rs73, "m_157456_", "(ILnet/minecraft/resources/Identifier;)V", Opcodes.INVOKESTATIC, cli73, "renderSystemSetShaderTexture", "(ILnet/minecraft/resources/Identifier;)V", false);
        for (String rsVoid : new String[]{"m_69453_", "m_69461_", "m_69478_"}) {
            registerMethod(rs73, rsVoid, "()V", Opcodes.INVOKESTATIC, cli73, "renderSystemNoOp", "()V", false);
        }
        registerMethod("net/minecraft/client/gui/Font", "m_92889_",
                "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/network/chat/Component;FFI)I",
                Opcodes.INVOKESTATIC, cli73, "fontDrawPoseStack",
                "(Lnet/minecraft/client/gui/Font;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/network/chat/Component;FFI)I", false);
        for (String scrOwner73 : new String[]{
                "net/minecraft/client/gui/screens/inventory/AbstractContainerScreen",
                "net/minecraft/client/gui/screens/Screen"
        }) {
            registerMethod(scrOwner73, "m_86412_", "(Lcom/mojang/blaze3d/vertex/PoseStack;IIF)V",
                    Opcodes.INVOKESTATIC, cli73, "screenRenderPoseStack",
                    "(Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;IIF)V", false);
            registerMethod(scrOwner73, "m_7333_", "(Lcom/mojang/blaze3d/vertex/PoseStack;)V",
                    Opcodes.INVOKESTATIC, cli73, "screenRenderBackgroundPoseStack",
                    "(Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;)V", false);
            registerMethod(scrOwner73, "m_7025_", "(Lcom/mojang/blaze3d/vertex/PoseStack;II)V",
                    Opcodes.INVOKESTATIC, cli73, "screenRenderTooltipPoseStack",
                    "(Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;II)V", false);
            registerMethod(scrOwner73, "m_93133_", "(Lcom/mojang/blaze3d/vertex/PoseStack;IIFFIIII)V",
                    Opcodes.INVOKESTATIC, cli73, "guiBlitPoseStack",
                    "(Lcom/mojang/blaze3d/vertex/PoseStack;IIFFIIII)V", false);
            registerMethod(scrOwner73, "keyPressed", "(III)Z",
                    Opcodes.INVOKESTATIC, cli73, "screenKeyPressed",
                    "(Ljava/lang/Object;III)Z", false);
        }
        registerMethod("net/minecraft/client/gui/components/EditBox", "m_86412_",
                "(Lcom/mojang/blaze3d/vertex/PoseStack;IIF)V",
                Opcodes.INVOKESTATIC, cli73, "screenRenderPoseStack",
                "(Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;IIF)V", false);
        registerMethod("net/minecraft/client/gui/components/EditBox", "keyPressed", "(III)Z",
                Opcodes.INVOKESTATIC, cli73, "editBoxKeyPressed",
                "(Lnet/minecraft/client/gui/components/EditBox;III)Z", false);
        registerMethod("net/minecraft/client/gui/components/EditBox", "moveCursorTo", "(I)V",
                Opcodes.INVOKESTATIC, cli73, "editBoxMoveCursorTo",
                "(Lnet/minecraft/client/gui/components/EditBox;I)V", false);
        registerMethod("net/minecraft/client/gui/components/EditBox", "tick", "()V",
                Opcodes.INVOKESTATIC, cli73, "editBoxTick",
                "(Lnet/minecraft/client/gui/components/EditBox;)V", false);
        registerMethod("net/minecraft/client/model/geom/ModelPart", "render",
                "(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V",
                Opcodes.INVOKESTATIC, cli73, "modelPartRenderRgba",
                "(Lnet/minecraft/client/model/geom/ModelPart;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V", false);
    }
}
