package io.github.mcbridge.transform;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * Class supertype hierarchy index backed by raw mod bytecode and classpath {@code .class} resources
 * so ASM frame computation does not force-initialize target Minecraft/mod classes during translation.
 */
public final class ClassHierarchyIndex {

    @FunctionalInterface
    public interface MethodNameResolver {
        String resolve(String owner, String name, String desc);
    }

    public record TypeNode(
            String superName,
            List<String> interfaces,
            boolean isInterface,
            Set<String> declaredMethods,
            Set<String> declaredFields
    ) {
        public TypeNode(String superName, List<String> interfaces, boolean isInterface) {
            this(superName, interfaces, isInterface, Set.of(), Set.of());
        }
    }

    private final Map<String, TypeNode> nodes = new ConcurrentHashMap<>();
    private final ClassLoader fallbackLoader;
    private volatile UnaryOperator<String> typeResolver;
    private volatile MethodNameResolver methodNameResolver = (o, n, d) -> n;

    public ClassHierarchyIndex(ClassLoader fallbackLoader) {
        this(fallbackLoader, UnaryOperator.identity());
    }

    public ClassHierarchyIndex(ClassLoader fallbackLoader, UnaryOperator<String> typeResolver) {
        this.fallbackLoader = fallbackLoader != null ? fallbackLoader : ClassHierarchyIndex.class.getClassLoader();
        this.typeResolver = typeResolver != null ? typeResolver : UnaryOperator.identity();
    }

    public void setTypeResolver(UnaryOperator<String> typeResolver) {
        this.typeResolver = typeResolver != null ? typeResolver : UnaryOperator.identity();
    }

    public void setMethodNameResolver(MethodNameResolver resolver) {
        this.methodNameResolver = resolver != null ? resolver : (o, n, d) -> n;
    }

    private String resolveType(String internalName) {
        if (internalName == null) {
            return null;
        }
        String resolved = typeResolver.apply(internalName);
        return resolved != null ? resolved : internalName;
    }

    private String remapDesc(String desc) {
        if (desc == null || desc.isEmpty() || !desc.contains("L")) {
            return desc;
        }
        try {
            if (desc.charAt(0) == '(') {
                Type mt = Type.getMethodType(desc);
                Type[] args = mt.getArgumentTypes();
                boolean changed = false;
                for (int i = 0; i < args.length; i++) {
                    Type r = remapAsmType(args[i]);
                    if (r != args[i]) {
                        args[i] = r;
                        changed = true;
                    }
                }
                Type ret = mt.getReturnType();
                Type rRet = remapAsmType(ret);
                if (rRet != ret) {
                    changed = true;
                }
                return changed ? Type.getMethodDescriptor(rRet, args) : desc;
            } else {
                Type t = Type.getType(desc);
                Type rt = remapAsmType(t);
                return rt != t ? rt.getDescriptor() : desc;
            }
        } catch (RuntimeException ignored) {
            return desc;
        }
    }

    private Type remapAsmType(Type t) {
        if (t.getSort() == Type.OBJECT) {
            String orig = t.getInternalName();
            String mapped = resolveType(orig);
            return !orig.equals(mapped) ? Type.getObjectType(mapped) : t;
        } else if (t.getSort() == Type.ARRAY) {
            Type elem = t.getElementType();
            Type mappedElem = remapAsmType(elem);
            if (mappedElem != elem) {
                return Type.getType("[".repeat(t.getDimensions()) + mappedElem.getDescriptor());
            }
        }
        return t;
    }

    public void indexClassBytes(byte[] classBytes) {
        if (classBytes == null || classBytes.length < 8) {
            return;
        }
        try {
            ClassReader reader = new ClassReader(classBytes);
            String name = reader.getClassName();
            String superName = resolveType(reader.getSuperName());
            String[] ifaces = reader.getInterfaces();
            List<String> ifaceList = ifaces != null
                    ? java.util.Arrays.stream(ifaces).map(this::resolveType).toList()
                    : List.of();
            boolean isIface = (reader.getAccess() & Opcodes.ACC_INTERFACE) != 0;
            Set<String> methods = new HashSet<>();
            Set<String> fields = new HashSet<>();
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public FieldVisitor visitField(int access, String fName, String fDesc, String sig, Object val) {
                    if (fName != null && fDesc != null) {
                        fields.add(fName + ":" + fDesc);
                        String mappedDesc = remapDesc(fDesc);
                        if (!mappedDesc.equals(fDesc)) {
                            fields.add(fName + ":" + mappedDesc);
                        }
                    }
                    return null;
                }

                @Override
                public MethodVisitor visitMethod(int access, String mName, String mDesc, String sig, String[] ex) {
                    if (mName != null && mDesc != null) {
                        methods.add(mName + mDesc);
                        String mappedDesc = remapDesc(mDesc);
                        if (!mappedDesc.equals(mDesc)) {
                            methods.add(mName + mappedDesc);
                        }
                        String mappedName = methodNameResolver.resolve(name, mName, mDesc);
                        if (mappedName != null && !mappedName.equals(mName)) {
                            methods.add(mappedName + mDesc);
                            methods.add(mappedName + mappedDesc);
                        }
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            TypeNode node = new TypeNode(superName, ifaceList, isIface, Set.copyOf(methods), Set.copyOf(fields));
            nodes.put(name, node);
            String resolvedName = resolveType(name);
            if (!resolvedName.equals(name)) {
                nodes.put(resolvedName, node);
            }
        } catch (RuntimeException ignored) {
        }
    }

    public void copyNodesFrom(ClassHierarchyIndex other) {
        if (other != null && other != this) {
            this.nodes.putAll(other.nodes);
        }
    }

    public String superOf(String internalName) {
        if (internalName == null) {
            return null;
        }
        TypeNode node = resolveNode(internalName);
        return node != null ? resolveType(node.superName()) : null;
    }

    public List<String> interfacesOf(String internalName) {
        if (internalName == null) {
            return List.of();
        }
        TypeNode node = resolveNode(internalName);
        return node != null ? node.interfaces() : List.of();
    }

    public boolean declaresMethod(String internalName, String name, String desc) {
        if (internalName == null || name == null || desc == null) {
            return false;
        }
        TypeNode node = resolveNode(internalName);
        if (node == null || node.declaredMethods().isEmpty()) {
            return false;
        }
        if (node.declaredMethods().contains(name + desc)) {
            return true;
        }
        String mappedDesc = remapDesc(desc);
        return !mappedDesc.equals(desc) && node.declaredMethods().contains(name + mappedDesc);
    }

    public boolean declaresField(String internalName, String name, String desc) {
        if (internalName == null || name == null || desc == null) {
            return false;
        }
        TypeNode node = resolveNode(internalName);
        if (node == null || node.declaredFields().isEmpty()) {
            return false;
        }
        if (node.declaredFields().contains(name + ":" + desc)) {
            return true;
        }
        String mappedDesc = remapDesc(desc);
        return !mappedDesc.equals(desc) && node.declaredFields().contains(name + ":" + mappedDesc);
    }

    public String getCommonSuperClass(String type1, String type2) {
        String r1 = resolveType(type1);
        String r2 = resolveType(type2);
        if (r1 == null || r2 == null) {
            return "java/lang/Object";
        }
        if (r1.equals(r2)) {
            return r1;
        }
        if ("java/lang/Object".equals(r1) || "java/lang/Object".equals(r2)) {
            return "java/lang/Object";
        }
        if (isAssignableFrom(r1, r2)) {
            return r1;
        }
        if (isAssignableFrom(r2, r1)) {
            return r2;
        }
        TypeNode node1 = resolveNode(r1);
        TypeNode node2 = resolveNode(r2);
        if ((node1 != null && node1.isInterface()) || (node2 != null && node2.isInterface())) {
            return "java/lang/Object";
        }
        Set<String> ancestors1 = collectSuperChain(r1);
        String cur = r2;
        Set<String> visited = new HashSet<>();
        while (cur != null && visited.add(cur)) {
            if (ancestors1.contains(cur)) {
                return resolveType(cur);
            }
            TypeNode node = resolveNode(cur);
            cur = node != null ? resolveType(node.superName()) : null;
        }
        return "java/lang/Object";
    }

    public boolean isAssignableFrom(String targetSuper, String candidate) {
        Set<String> visited = new HashSet<>();
        return walkSupers(resolveType(candidate), resolveType(targetSuper), visited);
    }

    /** Returns whether {@code internalName} is an interface, or {@code null} if unknown/array. */
    public Boolean isInterfaceOrNull(String internalName) {
        if (internalName == null || internalName.isEmpty() || internalName.charAt(0) == '[') {
            return null;
        }
        TypeNode node = resolveNode(internalName);
        return node != null ? node.isInterface() : null;
    }

    public boolean hasAncestorPrefix(String candidate, String prefix) {
        if (candidate == null || prefix == null) {
            return false;
        }
        Set<String> visited = new HashSet<>();
        return walkPrefix(resolveType(candidate), prefix, visited);
    }

    private boolean walkPrefix(String current, String prefix, Set<String> visited) {
        String resolvedCur = resolveType(current);
        if (resolvedCur == null || !visited.add(resolvedCur)) {
            return false;
        }
        if (resolvedCur.startsWith(prefix)) {
            return true;
        }
        TypeNode node = resolveNode(resolvedCur);
        if (node == null) {
            return false;
        }
        if (walkPrefix(node.superName(), prefix, visited)) {
            return true;
        }
        for (String iface : node.interfaces()) {
            if (walkPrefix(iface, prefix, visited)) {
                return true;
            }
        }
        return false;
    }

    private boolean walkSupers(String current, String target, Set<String> visited) {
        String resolvedCur = resolveType(current);
        if (resolvedCur == null || !visited.add(resolvedCur)) {
            return false;
        }
        if (resolvedCur.equals(target)) {
            return true;
        }
        TypeNode node = resolveNode(resolvedCur);
        if (node == null) {
            return false;
        }
        if (walkSupers(node.superName(), target, visited)) {
            return true;
        }
        for (String iface : node.interfaces()) {
            if (walkSupers(iface, target, visited)) {
                return true;
            }
        }
        return false;
    }

    private Set<String> collectSuperChain(String start) {
        Set<String> chain = new HashSet<>();
        String cur = resolveType(start);
        while (cur != null && chain.add(cur)) {
            TypeNode node = resolveNode(cur);
            cur = node != null ? resolveType(node.superName()) : null;
        }
        chain.add("java/lang/Object");
        return chain;
    }

    private TypeNode resolveNode(String internalName) {
        String resolved = resolveType(internalName);
        TypeNode cached = nodes.get(resolved);
        if (cached != null) {
            return cached;
        }
        cached = nodes.get(internalName);
        if (cached != null) {
            return cached;
        }
        String resource = resolved + ".class";
        if (fallbackLoader != null) {
            try (InputStream in = fallbackLoader.getResourceAsStream(resource)) {
                if (in != null) {
                    byte[] bytes = in.readAllBytes();
                    indexClassBytes(bytes);
                    TypeNode loaded = nodes.get(resolved);
                    if (loaded != null) {
                        nodes.putIfAbsent(internalName, loaded);
                        return loaded;
                    }
                }
            } catch (IOException ignored) {
            }
        }
        ClassLoader ownLoader = ClassHierarchyIndex.class.getClassLoader();
        if (resolved.startsWith("io/github/mcbridge/") && ownLoader != null && ownLoader != fallbackLoader) {
            try (InputStream in = ownLoader.getResourceAsStream(resource)) {
                if (in != null) {
                    byte[] bytes = in.readAllBytes();
                    indexClassBytes(bytes);
                    TypeNode loaded = nodes.get(resolved);
                    if (loaded != null) {
                        nodes.putIfAbsent(internalName, loaded);
                        return loaded;
                    }
                }
            } catch (IOException ignored) {
            }
        }
        String knownSuper = KNOWN_VANILLA_SUPERS.get(resolved);
        if (knownSuper != null) {
            TypeNode node = new TypeNode(resolveType(knownSuper), List.of(), false);
            nodes.put(resolved, node);
            nodes.putIfAbsent(internalName, node);
            return node;
        }
        if (resolved.startsWith("net/minecraft/")) {
            return null;
        }
        try {
            Class<?> cls = Class.forName(resolved.replace('/', '.'), false, fallbackLoader);
            Class<?> superCls = cls.getSuperclass();
            Class<?>[] ifaces = cls.getInterfaces();
            List<String> ifaceNames = java.util.Arrays.stream(ifaces)
                    .map(c -> resolveType(c.getName().replace('.', '/')))
                    .toList();
            TypeNode node = new TypeNode(
                    superCls != null ? resolveType(superCls.getName().replace('.', '/')) : null,
                    ifaceNames,
                    cls.isInterface()
            );
            nodes.put(resolved, node);
            nodes.putIfAbsent(internalName, node);
            return node;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static final Map<String, String> KNOWN_VANILLA_SUPERS = Map.ofEntries(
            Map.entry("net/minecraft/world/entity/Entity", "java/lang/Object"),
            Map.entry("io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyEntity", "net/minecraft/world/entity/Entity"),
            Map.entry("io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge$PartEntity", "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyEntity"),
            Map.entry("net/minecraft/world/entity/LivingEntity", "net/minecraft/world/entity/Entity"),
            Map.entry("net/minecraft/world/entity/Mob", "net/minecraft/world/entity/LivingEntity"),
            Map.entry("net/minecraft/world/entity/PathfinderMob", "net/minecraft/world/entity/Mob"),
            Map.entry("io/github/mcbridge/shim/vampirism/LegacyVampirismBridge$VampirismEntity", "net/minecraft/world/entity/PathfinderMob"),
            Map.entry("io/github/mcbridge/shim/vampirism/LegacyVampirismBridge$MinionEntity", "io/github/mcbridge/shim/vampirism/LegacyVampirismBridge$VampirismEntity"),
            Map.entry("net/minecraft/world/entity/AgeableMob", "net/minecraft/world/entity/PathfinderMob"),
            Map.entry("net/minecraft/world/entity/animal/Animal", "net/minecraft/world/entity/AgeableMob"),
            Map.entry("net/minecraft/world/entity/TamableAnimal", "net/minecraft/world/entity/animal/Animal"),
            Map.entry("net/minecraft/world/entity/animal/WaterAnimal", "net/minecraft/world/entity/PathfinderMob"),
            Map.entry("net/minecraft/world/entity/animal/fish/WaterAnimal", "net/minecraft/world/entity/PathfinderMob"),
            Map.entry("net/minecraft/world/entity/animal/FlyingAnimal", "net/minecraft/world/entity/animal/Animal"),
            Map.entry("net/minecraft/world/entity/animal/ShoulderRidingEntity", "net/minecraft/world/entity/TamableAnimal"),
            Map.entry("net/minecraft/world/entity/animal/AbstractGolem", "net/minecraft/world/entity/PathfinderMob"),
            Map.entry("net/minecraft/world/entity/animal/golem/AbstractGolem", "net/minecraft/world/entity/PathfinderMob"),
            Map.entry("net/minecraft/world/entity/monster/Monster", "net/minecraft/world/entity/PathfinderMob"),
            Map.entry("net/minecraft/world/entity/raid/Raider", "net/minecraft/world/entity/monster/Monster"),
            Map.entry("net/minecraft/world/entity/monster/AbstractIllager", "net/minecraft/world/entity/raid/Raider"),
            Map.entry("net/minecraft/world/entity/monster/illager/AbstractIllager", "net/minecraft/world/entity/raid/Raider"),
            Map.entry("net/minecraft/world/entity/monster/SpellcasterIllager", "net/minecraft/world/entity/monster/illager/AbstractIllager"),
            Map.entry("net/minecraft/world/entity/monster/illager/SpellcasterIllager", "net/minecraft/world/entity/monster/illager/AbstractIllager"),
            Map.entry("net/minecraft/world/entity/npc/AbstractVillager", "net/minecraft/world/entity/AgeableMob"),
            Map.entry("net/minecraft/world/entity/npc/villager/AbstractVillager", "net/minecraft/world/entity/AgeableMob"),
            Map.entry("net/minecraft/world/entity/npc/Villager", "net/minecraft/world/entity/npc/villager/AbstractVillager"),
            Map.entry("net/minecraft/world/entity/npc/villager/Villager", "net/minecraft/world/entity/npc/villager/AbstractVillager"),
            Map.entry("io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyVillager", "net/minecraft/world/entity/npc/villager/Villager"),
            Map.entry("net/minecraft/world/entity/npc/WanderingTrader", "net/minecraft/world/entity/npc/villager/AbstractVillager"),
            Map.entry("net/minecraft/world/entity/npc/wanderingtrader/WanderingTrader", "net/minecraft/world/entity/npc/villager/AbstractVillager"),
            Map.entry("net/minecraft/world/entity/Avatar", "net/minecraft/world/entity/LivingEntity"),
            Map.entry("net/minecraft/world/entity/player/Player", "net/minecraft/world/entity/Avatar"),
            Map.entry("net/minecraft/server/level/ServerPlayer", "net/minecraft/world/entity/player/Player"),
            Map.entry("net/minecraft/client/player/AbstractClientPlayer", "net/minecraft/world/entity/player/Player"),
            Map.entry("net/minecraft/client/player/LocalPlayer", "net/minecraft/client/player/AbstractClientPlayer"),
            Map.entry("net/minecraft/world/entity/projectile/Projectile", "net/minecraft/world/entity/Entity"),
            Map.entry("io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyProjectile", "net/minecraft/world/entity/projectile/Projectile"),
            Map.entry("net/minecraft/world/entity/projectile/ThrowableProjectile", "net/minecraft/world/entity/projectile/Projectile"),
            Map.entry("io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyThrowableProjectile", "net/minecraft/world/entity/projectile/ThrowableProjectile"),
            Map.entry("net/minecraft/world/entity/projectile/ThrowableItemProjectile", "net/minecraft/world/entity/projectile/ThrowableProjectile"),
            Map.entry("net/minecraft/world/entity/projectile/throwableitemprojectile/ThrowableItemProjectile", "net/minecraft/world/entity/projectile/ThrowableProjectile"),
            Map.entry("net/minecraft/world/entity/projectile/AbstractArrow", "net/minecraft/world/entity/projectile/Projectile"),
            Map.entry("net/minecraft/world/entity/projectile/arrow/AbstractArrow", "net/minecraft/world/entity/projectile/Projectile"),
            Map.entry("net/minecraft/world/entity/projectile/Arrow", "net/minecraft/world/entity/projectile/arrow/AbstractArrow"),
            Map.entry("net/minecraft/world/entity/projectile/arrow/Arrow", "net/minecraft/world/entity/projectile/arrow/AbstractArrow"),
            Map.entry("net/minecraft/world/entity/projectile/HurtingProjectile", "net/minecraft/world/entity/projectile/Projectile"),
            Map.entry("net/minecraft/world/entity/projectile/hurtingprojectile/HurtingProjectile", "net/minecraft/world/entity/projectile/Projectile"),
            Map.entry("net/minecraft/world/entity/projectile/Fireball", "net/minecraft/world/entity/projectile/hurtingprojectile/HurtingProjectile"),
            Map.entry("net/minecraft/world/entity/projectile/hurtingprojectile/Fireball", "net/minecraft/world/entity/projectile/hurtingprojectile/HurtingProjectile"),
            Map.entry("net/minecraft/world/entity/vehicle/VehicleEntity", "net/minecraft/world/entity/Entity"),
            Map.entry("net/minecraft/world/entity/vehicle/boat/AbstractBoat", "net/minecraft/world/entity/vehicle/VehicleEntity"),
            Map.entry("net/minecraft/world/entity/vehicle/boat/Boat", "net/minecraft/world/entity/vehicle/boat/AbstractBoat"),
            Map.entry("net/minecraft/world/entity/vehicle/boat/ChestBoat", "net/minecraft/world/entity/vehicle/boat/Boat"),
            Map.entry("net/minecraft/world/entity/vehicle/minecart/AbstractMinecart", "net/minecraft/world/entity/vehicle/VehicleEntity"),
            Map.entry("net/minecraft/world/level/block/entity/BaseContainerBlockEntity", "net/minecraft/world/level/block/entity/BlockEntity"),
            Map.entry("net/minecraft/world/level/block/entity/RandomizableContainerBlockEntity", "net/minecraft/world/level/block/entity/BaseContainerBlockEntity"),
            Map.entry("net/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity", "net/minecraft/world/level/block/entity/BaseContainerBlockEntity"),
            Map.entry("net/minecraft/world/level/block/entity/FurnaceBlockEntity", "net/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity"),
            Map.entry("net/minecraft/world/level/block/entity/ChiseledBookShelfBlockEntity", "net/minecraft/world/level/block/entity/BlockEntity"),
            Map.entry("net/minecraft/world/level/block/Block", "net/minecraft/world/level/block/state/BlockBehaviour"),
            Map.entry("net/minecraft/world/level/block/BaseEntityBlock", "net/minecraft/world/level/block/Block"),
            Map.entry("net/minecraft/world/level/block/RotatedPillarBlock", "net/minecraft/world/level/block/Block"),
            Map.entry("net/minecraft/world/level/block/VegetationBlock", "net/minecraft/world/level/block/Block"),
            Map.entry("net/minecraft/world/level/block/BushBlock", "net/minecraft/world/level/block/VegetationBlock"),
            Map.entry("net/minecraft/world/item/BlockItem", "net/minecraft/world/item/Item"),
            Map.entry("net/minecraft/world/item/ProjectileWeaponItem", "net/minecraft/world/item/Item"),
            Map.entry("net/minecraft/world/item/BowItem", "net/minecraft/world/item/ProjectileWeaponItem"),
            Map.entry("io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacyArmorItem", "net/minecraft/world/item/Item"),
            Map.entry("io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacyHoeItem", "net/minecraft/world/item/Item"),
            Map.entry("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyMobBucketItem", "net/minecraft/world/item/Item"),
            Map.entry("net/minecraft/client/gui/screens/inventory/AbstractContainerScreen", "net/minecraft/client/gui/screens/Screen"),
            Map.entry("net/minecraft/client/gui/screens/options/OptionsSubScreen", "net/minecraft/client/gui/screens/Screen"),
            Map.entry("net/minecraft/client/gui/components/Button", "net/minecraft/client/gui/components/AbstractButton"),
            Map.entry("net/minecraft/client/gui/components/AbstractButton", "net/minecraft/client/gui/components/AbstractWidget"),
            Map.entry("net/minecraft/client/model/EntityModel", "net/minecraft/client/model/Model"),
            Map.entry("net/minecraft/client/model/HumanoidModel", "net/minecraft/client/model/EntityModel"),
            Map.entry("net/minecraft/client/model/player/PlayerModel", "net/minecraft/client/model/HumanoidModel"),
            Map.entry("io/github/mcbridge/shim/mc/LegacyClientShims$LegacyModel", "net/minecraft/client/model/Model"),
            Map.entry("io/github/mcbridge/shim/mc/LegacyClientShims$LegacyEntityModel", "net/minecraft/client/model/EntityModel"),
            Map.entry("io/github/mcbridge/shim/mc/LegacyClientShims$HierarchicalModel", "net/minecraft/client/model/EntityModel"),
            Map.entry("io/github/mcbridge/shim/mc/LegacyClientShims$ListModel", "io/github/mcbridge/shim/mc/LegacyClientShims$HierarchicalModel"),
            Map.entry("net/minecraft/client/renderer/entity/LivingEntityRenderer", "net/minecraft/client/renderer/entity/EntityRenderer"),
            Map.entry("net/minecraft/client/renderer/entity/MobRenderer", "net/minecraft/client/renderer/entity/LivingEntityRenderer"),
            Map.entry("net/minecraft/client/renderer/entity/ArrowRenderer", "net/minecraft/client/renderer/entity/EntityRenderer"),
            Map.entry("io/github/mcbridge/shim/mc/LegacyClientShims$PlayerRendererShim", "net/minecraft/client/renderer/entity/LivingEntityRenderer"),
            Map.entry("net/minecraft/client/renderer/entity/layers/HumanoidArmorLayer", "net/minecraft/client/renderer/entity/layers/RenderLayer"),
            Map.entry("net/minecraft/client/renderer/entity/state/LivingEntityRenderState", "net/minecraft/client/renderer/entity/state/EntityRenderState"),
            Map.entry("net/minecraft/client/renderer/entity/state/ArmedEntityRenderState", "net/minecraft/client/renderer/entity/state/LivingEntityRenderState"),
            Map.entry("net/minecraft/client/renderer/entity/state/HumanoidRenderState", "net/minecraft/client/renderer/entity/state/ArmedEntityRenderState"),
            Map.entry("net/minecraft/client/renderer/entity/state/AvatarRenderState", "net/minecraft/client/renderer/entity/state/HumanoidRenderState"),
            Map.entry("net/minecraft/client/renderer/texture/SimpleTexture", "net/minecraft/client/renderer/texture/ReloadableTexture"),
            Map.entry("net/minecraft/client/renderer/texture/ReloadableTexture", "net/minecraft/client/renderer/texture/AbstractTexture"),
            Map.entry("net/minecraft/client/renderer/texture/DynamicTexture", "net/minecraft/client/renderer/texture/AbstractTexture"),
            Map.entry("io/github/mcbridge/shim/mc/LegacyClientShims$TextureSheetParticle", "net/minecraft/client/particle/SingleQuadParticle"),
            Map.entry("net/minecraft/client/particle/SingleQuadParticle", "net/minecraft/client/particle/Particle"),
            Map.entry("net/minecraft/client/particle/SimpleAnimatedParticle", "net/minecraft/client/particle/SingleQuadParticle"),
            Map.entry("net/minecraft/client/particle/TerrainParticle", "net/minecraft/client/particle/SingleQuadParticle"),
            Map.entry("net/minecraft/client/particle/WaterDropParticle", "net/minecraft/client/particle/SingleQuadParticle"),
            Map.entry("net/minecraft/world/level/pathfinder/WalkNodeEvaluator", "net/minecraft/world/level/pathfinder/NodeEvaluator")
    );
}
