package io.github.mcbridge.transform;

import io.github.mcbridge.metadata.ModMetadataRewriter.ForgeModEntry;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.util.List;
import java.util.Objects;

/**
 * Translates legacy Fabric/Forge/NeoForge mod classes to MC 26.3 compatible bytecode.
 *
 * <p>Addresses ASM frame computation errors (such as {@code NegativeArraySizeException: -2} when
 * recomputing complex client render methods) by falling back to {@code COMPUTE_MAXS} with
 * {@code EXPAND_FRAMES} so {@code ClassRemapper} still updates stack-map frame types and preserves
 * valid member/class redirects instead of discarding transforms.
 */
public final class ClassTransformPipeline {

    public record TransformResult(byte[] bytes, boolean modified, boolean frameFallbackUsed) {}

    private static final SetOfAnnotations FORGE_MOD_ANNOTATIONS = new SetOfAnnotations();

    private final BridgeMappingsRegistry registry;
    private final ClassHierarchyIndex hierarchyIndex;

    public ClassTransformPipeline(BridgeMappingsRegistry registry, ClassHierarchyIndex hierarchyIndex) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.hierarchyIndex = hierarchyIndex != null ? hierarchyIndex : new ClassHierarchyIndex(null);
        this.hierarchyIndex.setTypeResolver(registry::resolveClass);
        this.hierarchyIndex.setMethodNameResolver(registry::resolveTinyMethodName);
    }

    public TransformResult transformClass(byte[] originalBytes) {
        ClassReader reader = new ClassReader(originalBytes);
        hierarchyIndex.indexClassBytes(originalBytes);

        try {
            byte[] framed = runPass(reader, true, ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS, ClassReader.EXPAND_FRAMES);
            boolean modified = !java.util.Arrays.equals(originalBytes, framed);
            return new TransformResult(framed, modified, false);
        } catch (RuntimeException frameError) {
            try {
                // Retry preserving remapped StackMapTable entries via COMPUTE_MAXS with a fresh CP
                // so pure class/method/field redirects are never thrown away by ASM COMPUTE_FRAMES bugs.
                byte[] maxsOnly = runPass(reader, true, ClassWriter.COMPUTE_MAXS, ClassReader.EXPAND_FRAMES);
                boolean modified = !java.util.Arrays.equals(originalBytes, maxsOnly);
                return new TransformResult(maxsOnly, modified, true);
            } catch (RuntimeException ignored) {
                return new TransformResult(originalBytes, false, true);
            }
        }
    }

    /** Detects {@code @Mod("modid")} annotations on Forge or NeoForge classes without loading them. */
    public static void scanForgeModAnnotation(byte[] classBytes, List<ForgeModEntry> out) {
        if (classBytes == null || classBytes.length < 8) {
            return;
        }
        try {
            ClassReader reader = new ClassReader(classBytes);
            String internalName = reader.getClassName();
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    if (FORGE_MOD_ANNOTATIONS.matches(descriptor)) {
                        return new AnnotationVisitor(Opcodes.ASM9) {
                            String modId;

                            @Override
                            public void visit(String name, Object value) {
                                if (("value".equals(name) || "modid".equals(name)) && value instanceof String s) {
                                    this.modId = s;
                                }
                            }

                            @Override
                            public void visitEnd() {
                                out.add(new ForgeModEntry(modId, internalName.replace('/', '.')));
                            }
                        };
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (RuntimeException ignored) {
        }
    }

    /** Detects Forge/NeoForge {@code @EventBusSubscriber} classes with non-datagen static {@code @SubscribeEvent} handlers. */
    public static void scanEventBusSubscriberAnnotation(
            byte[] classBytes,
            List<io.github.mcbridge.metadata.ModMetadataRewriter.EventBusSubscriberEntry> out
    ) {
        if (classBytes == null || classBytes.length < 8 || out == null) {
            return;
        }
        try {
            ClassReader reader = new ClassReader(classBytes);
            String internalName = reader.getClassName();
            final boolean[] hasAnn = {false};
            final String[] modId = {null};
            final String[] bus = {"AUTO"};
            final boolean[] sawClient = {false};
            final boolean[] sawServer = {false};
            final int[] staticHandlers = {0};
            final boolean[] hasNonGatherData = {false};

            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    if ("Lnet/minecraftforge/fml/common/Mod$EventBusSubscriber;".equals(descriptor)
                            || "Lnet/neoforged/fml/common/EventBusSubscriber;".equals(descriptor)) {
                        hasAnn[0] = true;
                        return new AnnotationVisitor(Opcodes.ASM9) {
                            @Override
                            public void visit(String name, Object value) {
                                if ("modid".equals(name) && value instanceof String s && !s.isBlank()) {
                                    modId[0] = s;
                                }
                            }

                            @Override
                            public void visitEnum(String name, String desc, String value) {
                                if ("bus".equals(name)) {
                                    if ("MOD".equals(value)) {
                                        bus[0] = "MOD";
                                    } else if ("FORGE".equals(value) || "GAME".equals(value)) {
                                        bus[0] = "GAME";
                                    }
                                } else if ("value".equals(name)) {
                                    recordDistValue(value);
                                }
                            }

                            @Override
                            public AnnotationVisitor visitArray(String name) {
                                if (!"value".equals(name)) {
                                    return null;
                                }
                                return new AnnotationVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitEnum(String elemName, String desc, String value) {
                                        recordDistValue(value);
                                    }
                                };
                            }

                            private void recordDistValue(String distVal) {
                                if ("CLIENT".equals(distVal)) {
                                    sawClient[0] = true;
                                } else if ("DEDICATED_SERVER".equals(distVal)) {
                                    sawServer[0] = true;
                                }
                            }
                        };
                    }
                    return null;
                }

                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    if (!hasAnn[0] || (access & Opcodes.ACC_STATIC) == 0 || descriptor == null) {
                        return null;
                    }
                    Type[] params = Type.getArgumentTypes(descriptor);
                    if (params.length != 1) {
                        return null;
                    }
                    String paramDesc = params[0].getDescriptor();
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                            if ("Lnet/minecraftforge/eventbus/api/SubscribeEvent;".equals(desc)
                                    || "Lnet/neoforged/bus/api/SubscribeEvent;".equals(desc)
                                    || "Lio/github/mcbridge/shim/forge/LegacySubscribeEvent;".equals(desc)) {
                                staticHandlers[0]++;
                                if (!paramDesc.contains("GatherDataEvent")) {
                                    hasNonGatherData[0] = true;
                                }
                            }
                            return null;
                        }
                    };
                }

                @Override
                public void visitEnd() {
                    if (hasAnn[0] && staticHandlers[0] > 0 && hasNonGatherData[0]) {
                        String side;
                        if (sawClient[0] && !sawServer[0]) {
                            side = "CLIENT";
                        } else if (sawServer[0] && !sawClient[0]) {
                            side = "SERVER";
                        } else {
                            side = "BOTH";
                        }
                        out.add(new io.github.mcbridge.metadata.ModMetadataRewriter.EventBusSubscriberEntry(
                                modId[0],
                                internalName.replace('/', '.'),
                                bus[0],
                                side
                        ));
                    }
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (RuntimeException ignored) {
        }
    }

    /** Checks whether a class references any class, method, or field targeted by this bridge. */
    public boolean referencesLegacyApi(byte[] classBytes) {
        if (classBytes == null || classBytes.length < 8) {
            return false;
        }
        boolean[] hit = {false};
        try {
            ClassReader reader = new ClassReader(classBytes);
            hierarchyIndex.indexClassBytes(classBytes);
            String className = reader.getClassName();
            if (className != null && !className.equals(registry.resolveClass(className))) {
                return true;
            }
            boolean isMixin = isMixinClass(reader);
            String superName = reader.getSuperName();
            if (superName != null && (!superName.equals(registry.resolveClass(superName))
                    || (!isMixin && (SUPERCLASS_ADAPTERS.containsKey(superName)
                    || SUPERCLASS_ADAPTERS.containsKey(registry.resolveClass(superName)))))) {
                return true;
            }
            String[] ifaces = reader.getInterfaces();
            if (ifaces != null) {
                for (String iface : ifaces) {
                    if (!iface.equals(registry.resolveClass(iface))
                            || "net/minecraft/world/item/crafting/RecipeSerializer".equals(iface)) {
                        return true;
                    }
                }
            }
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                    if (hit[0]) {
                        return null;
                    }
                    return scanMixinAnnotation(super.visitAnnotation(desc, visible), hit, registry);
                }

                @Override
                public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
                    if (descriptor != null && !descriptor.equals(MixinAndWidenerRewriter.remapDescriptor(descriptor, registry))) {
                        hit[0] = true;
                        return null;
                    }
                    if ((access & Opcodes.ACC_STATIC) != 0) {
                        return new FieldVisitor(Opcodes.ASM9) {
                            @Override
                            public AnnotationVisitor visitAnnotation(String annDesc, boolean visible) {
                                if (isStaticAutowiredAnnotation(annDesc)) {
                                    hit[0] = true;
                                }
                                return scanMixinAnnotation(null, hit, registry);
                            }
                        };
                    }
                    return new FieldVisitor(Opcodes.ASM9) {
                        @Override
                        public AnnotationVisitor visitAnnotation(String annDesc, boolean visible) {
                            return scanMixinAnnotation(null, hit, registry);
                        }
                    };
                }

                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    if (hit[0]) {
                        return null;
                    }
                    if (descriptor != null && !descriptor.equals(MixinAndWidenerRewriter.remapDescriptor(descriptor, registry))) {
                        hit[0] = true;
                        return null;
                    }
                    if (!isMixin && "defineSynchedData".equals(name) && "()V".equals(descriptor)) {
                        hit[0] = true;
                        return null;
                    }
                    if (descriptor != null
                            && (descriptor.endsWith(")Lnet/minecraft/world/item/enchantment/Enchantment;")
                            || descriptor.endsWith(")Lnet/minecraft/class_1887;")
                            || descriptor.endsWith(")Lnet/minecraft/world/item/crafting/RecipeSerializer;")
                            || descriptor.endsWith(")Lnet/minecraft/class_1865;"))) {
                        hit[0] = true;
                        return null;
                    }
                    String mappedName = registry.resolveTinyMethodName(reader.getClassName(), name, descriptor);
                    if ((mappedName != null && !mappedName.equals(name))
                            || ("getDropItem".equals(name) || "method_7557".equals(name))
                            && ("()Lnet/minecraft/world/item/Item;".equals(descriptor) || "()Lnet/minecraft/class_1792;".equals(descriptor))) {
                        hit[0] = true;
                        return null;
                    }
                    if (!isMixin && ("getRemainingPersistentAngerTime".equals(name) && "()I".equals(descriptor)
                            || "setRemainingPersistentAngerTime".equals(name) && "(I)V".equals(descriptor)
                            || "getPersistentAngerTarget".equals(name) && "()Ljava/util/UUID;".equals(descriptor)
                            || "setPersistentAngerTarget".equals(name) && "(Ljava/util/UUID;)V".equals(descriptor))) {
                        hit[0] = true;
                        return null;
                    }
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public AnnotationVisitor visitAnnotation(String annDesc, boolean visible) {
                            return scanMixinAnnotation(null, hit, registry);
                        }

                        @Override
                        public void visitTypeInsn(int opcode, String type) {
                            if (type != null && (!type.equals(registry.resolveClass(type)) || isStrippedAccessorCast(type))) {
                                hit[0] = true;
                            }
                        }

                        @Override
                        public void visitLdcInsn(Object value) {
                            if (value instanceof Type t) {
                                String desc = t.getDescriptor();
                                if (desc != null && !desc.equals(MixinAndWidenerRewriter.remapDescriptor(desc, registry))) {
                                    hit[0] = true;
                                }
                            }
                        }

                        @Override
                        public void visitMethodInsn(int opcode, String owner, String mName, String mDesc, boolean isInterface) {
                            String tinyName = registry.resolveTinyMethodName(owner, mName, mDesc);
                            String mappedOwner = owner != null ? registry.resolveClass(owner) : null;
                            String mappedDesc = mDesc != null ? MixinAndWidenerRewriter.remapDescriptor(mDesc, registry) : null;
                            if ((owner != null && !owner.equals(mappedOwner))
                                    || !mName.equals(tinyName)
                                    || registry.resolveMethodRedirect(owner, mName, mDesc, opcode, hierarchyIndex) != null
                                    || registry.resolveMethodRedirect(mappedOwner, tinyName, mappedDesc, opcode, hierarchyIndex) != null
                                    || (opcode == Opcodes.INVOKESPECIAL && "<init>".equals(mName)
                                    && (registry.resolveConstructorFactory(owner, mDesc) != null
                                    || registry.resolveConstructorFactory(mappedOwner, mappedDesc) != null))
                                    || isRemovedBlockCodecHelper(opcode, owner, mName, mDesc, hierarchyIndex)
                                    || isLegacyEntityCall(opcode, mappedOwner, tinyName, mappedDesc, hierarchyIndex)
                                    || (opcode == Opcodes.INVOKESTATIC
                                    && "isEntityUpsideDown".equals(tinyName)
                                    && "(Lnet/minecraft/world/entity/LivingEntity;)Z".equals(mappedDesc)
                                    && isLivingEntityRendererHierarchyOwner(mappedOwner, hierarchyIndex))
                                    || isVanillaNeutralMobAngerCall(opcode, mappedOwner, tinyName, mappedDesc)
                                    || hasInterfaceInvocationMismatch(opcode, mappedOwner, tinyName, mappedDesc, isInterface, hierarchyIndex)) {
                                hit[0] = true;
                            }
                        }

                        @Override
                        public void visitFieldInsn(int opcode, String owner, String fName, String fDesc) {
                            String tinyField = registry.resolveTinyField(owner, fName, fDesc);
                            String mappedOwner = owner != null ? registry.resolveClass(owner) : null;
                            String mappedDesc = fDesc != null ? MixinAndWidenerRewriter.remapDescriptor(fDesc, registry) : null;
                            if ((owner != null && !owner.equals(mappedOwner))
                                    || !fName.equals(tinyField)
                                    || registry.resolveFieldRedirect(owner, fName, fDesc, hierarchyIndex) != null
                                    || registry.resolveFieldRedirect(mappedOwner, tinyField, mappedDesc, hierarchyIndex) != null
                                    || (opcode == Opcodes.GETSTATIC
                                    && "net/minecraft/world/level/levelgen/feature/Feature".equals(mappedOwner)
                                    && "Lnet/minecraft/world/level/levelgen/feature/Feature;".equals(mappedDesc))
                                    || (opcode == Opcodes.GETSTATIC
                                    && "net/minecraft/sounds/SoundEvents".equals(mappedOwner)
                                    && "Lnet/minecraft/sounds/SoundEvent;".equals(mappedDesc))
                                    || (opcode == Opcodes.GETSTATIC
                                    && "net/minecraft/world/item/enchantment/Enchantments".equals(mappedOwner)
                                    && "Lnet/minecraft/world/item/enchantment/Enchantment;".equals(mappedDesc))
                                    || (opcode == Opcodes.GETSTATIC
                                    && "net/minecraft/core/cauldron/CauldronInteraction".equals(mappedOwner)
                                    && "Ljava/util/Map;".equals(mappedDesc))
                                    || (opcode == Opcodes.GETSTATIC
                                    && "net/minecraft/world/item/alchemy/Potions".equals(mappedOwner)
                                    && ("Lnet/minecraft/world/item/alchemy/Potion;".equals(mappedDesc)
                                    || "Lnet/minecraft/core/Holder$Reference;".equals(mappedDesc)))
                                    || ((opcode == Opcodes.GETFIELD || opcode == Opcodes.PUTFIELD)
                                    && "net/minecraft/client/Minecraft".equals(mappedOwner)
                                    && (("Lnet/minecraft/client/gui/screens/Screen;".equals(mappedDesc)
                                    && ("screen".equals(tinyField) || "field_1755".equals(fName) || "f_91080_".equals(fName)))
                                    || ("Lnet/minecraft/client/gui/screens/Overlay;".equals(mappedDesc)
                                    && ("overlay".equals(tinyField) || "field_18174".equals(fName) || "f_91081_".equals(fName)))))
                                    || (opcode == Opcodes.GETSTATIC
                                    && "net/minecraft/client/model/geom/ModelLayers".equals(mappedOwner)
                                    && "Lnet/minecraft/client/model/geom/ModelLayerLocation;".equals(mappedDesc)
                                    && (tinyField.endsWith("_INNER_ARMOR") || tinyField.endsWith("_OUTER_ARMOR")))
                                    || (opcode == Opcodes.GETSTATIC && registry.resolveDyedCollectionField(owner, fName, fDesc) != null)
                                    || isLegacyRecordFieldAccess(opcode, mappedOwner, tinyField, mappedDesc)
                                    || (("hurtMarked".equals(tinyField) || "hasImpulse".equals(tinyField)) && "Z".equals(mappedDesc))
                                    || (opcode == Opcodes.GETFIELD
                                    && "swinging".equals(tinyField)
                                    && "Z".equals(mappedDesc)
                                    && isEntityHierarchyOwner(mappedOwner, hierarchyIndex))
                                    || resolveV57EntityFieldRedirect(opcode, mappedOwner, tinyField, mappedDesc, hierarchyIndex) != null
                                    || resolveEntityModelFieldRedirect(opcode, mappedOwner, tinyField, mappedDesc, hierarchyIndex) != null
                                    || resolveEntityRenderStateFieldRedirect(opcode, mappedOwner, tinyField, mappedDesc, hierarchyIndex) != null
                                    || ((opcode == Opcodes.GETFIELD || opcode == Opcodes.PUTFIELD)
                                    && "portalEntrancePos".equals(tinyField)
                                    && "Lnet/minecraft/core/BlockPos;".equals(mappedDesc)
                                    && isEntityHierarchyOwner(mappedOwner, hierarchyIndex))
                                    || (opcode == Opcodes.GETSTATIC
                                    && "net/minecraft/world/level/gameevent/GameEvent".equals(mappedOwner)
                                    && "Lnet/minecraft/world/level/gameevent/GameEvent;".equals(mappedDesc))
                                    || (opcode == Opcodes.GETFIELD
                                    && "net/minecraft/world/level/block/FenceGateBlock".equals(mappedOwner)
                                    && ("openSound".equals(tinyField) || "closeSound".equals(tinyField))
                                    && "Lnet/minecraft/sounds/SoundEvent;".equals(mappedDesc))
                                    || ((opcode == Opcodes.GETFIELD || opcode == Opcodes.PUTFIELD)
                                    && "fallDistance".equals(tinyField)
                                    && "F".equals(mappedDesc)
                                    && isEntityHierarchyOwner(mappedOwner, hierarchyIndex))
                                    || ((opcode == Opcodes.GETFIELD || opcode == Opcodes.PUTFIELD)
                                    && "net/minecraft/client/Options".equals(mappedOwner)
                                    && "hideGui".equals(tinyField)
                                    && "Z".equals(mappedDesc))
                                    || ((opcode == Opcodes.GETFIELD || opcode == Opcodes.PUTFIELD)
                                    && ("ear".equals(tinyField) || "cloak".equals(tinyField))
                                    && "Lnet/minecraft/client/model/geom/ModelPart;".equals(mappedDesc)
                                    && isPlayerModelHierarchyOwner(mappedOwner, hierarchyIndex))
                                    || (opcode == Opcodes.GETFIELD
                                    && "net/minecraft/world/entity/player/Inventory".equals(mappedOwner)
                                    && ("armor".equals(tinyField) || "offhand".equals(tinyField))
                                    && "Lnet/minecraft/core/NonNullList;".equals(mappedDesc))
                                    || (opcode == Opcodes.GETSTATIC
                                    && isRenderTypeSubclassField(mappedOwner, tinyField, mappedDesc, hierarchyIndex))
                                    || (opcode == Opcodes.GETFIELD
                                    && "net/minecraft/client/renderer/RenderBuffers".equals(mappedOwner)
                                    && ("fixedBuffers".equals(tinyField) || "f_110093_".equals(tinyField) || "field_20956".equals(tinyField))
                                    && "Ljava/util/SortedMap;".equals(mappedDesc))) {
                                hit[0] = true;
                            }
                        }

                        @Override
                        public void visitInvokeDynamicInsn(String indyName, String indyDesc, org.objectweb.asm.Handle bsm, Object... bsmArgs) {
                            if (indyHandleNeedsTransform(bsm, registry, hierarchyIndex)) {
                                hit[0] = true;
                                return;
                            }
                            if (bsmArgs != null) {
                                for (Object arg : bsmArgs) {
                                    if (arg instanceof org.objectweb.asm.Handle h && indyHandleNeedsTransform(h, registry, hierarchyIndex)) {
                                        hit[0] = true;
                                        return;
                                    }
                                    if (arg instanceof Type t && !t.getDescriptor().equals(MixinAndWidenerRewriter.remapDescriptor(t.getDescriptor(), registry))) {
                                        hit[0] = true;
                                        return;
                                    }
                                }
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (RuntimeException ignored) {
        }
        return hit[0];
    }

    private byte[] runPass(ClassReader reader, boolean optimizeReader, int writerFlags, int readerFlags) {
        SafeFrameClassWriter writer = optimizeReader
                ? new SafeFrameClassWriter(writerFlags, hierarchyIndex)
                : new SafeFrameClassWriter(reader, writerFlags, hierarchyIndex);

        BridgeRemapper remapper = new BridgeRemapper(registry);
        boolean isMixin = isMixinClass(reader);
        ClassVisitor redirectVisitor = new RedirectingClassVisitor(writer, registry, hierarchyIndex, isMixin);
        ClassVisitor remappingVisitor = new ClassRemapper(redirectVisitor, remapper);

        reader.accept(remappingVisitor, readerFlags);
        return writer.toByteArray();
    }

    private static boolean isMixinClass(ClassReader reader) {
        boolean[] isMixin = {false};
        try {
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    if ("Lorg/spongepowered/asm/mixin/Mixin;".equals(descriptor)) {
                        isMixin[0] = true;
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (RuntimeException ignored) {
        }
        return isMixin[0];
    }

    private static boolean isStaticAutowiredAnnotation(String annDesc) {
        return "Ltamaized/beanification/Autowired;".equals(annDesc)
                || "Lio/github/mcbridge/shim/external/LegacyExternalLibsBridge$Autowired;".equals(annDesc);
    }

    private static final java.util.Map<String, String> SUPERCLASS_ADAPTERS = java.util.Map.ofEntries(
            java.util.Map.entry(
                    "net/minecraft/world/entity/Entity",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyEntity"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/entity/projectile/Projectile",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyProjectile"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/entity/projectile/ThrowableProjectile",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyThrowableProjectile"
            ),
            java.util.Map.entry(
                    "net/minecraft/client/model/EntityModel",
                    "io/github/mcbridge/shim/mc/LegacyClientShims$LegacyEntityModel"
            ),
            java.util.Map.entry(
                    "net/minecraft/client/model/Model",
                    "io/github/mcbridge/shim/mc/LegacyClientShims$LegacyModel"
            ),
            java.util.Map.entry(
                    "net/minecraft/client/renderer/entity/layers/ItemInHandLayer",
                    "io/github/mcbridge/shim/mc/LegacyClientShims$LegacyItemInHandLayer"
            ),
            java.util.Map.entry(
                    "net/minecraft/client/renderer/entity/layers/PlayerItemInHandLayer",
                    "io/github/mcbridge/shim/mc/LegacyClientShims$LegacyPlayerItemInHandLayer"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/LeavesBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyLeavesBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/UntintedParticleLeavesBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyUntintedParticleLeavesBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/grower/TreeGrower",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyTreeGrower"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/FlowerPotBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyFlowerPotBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/effect/MobEffect",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyMobEffect"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/feature/Feature",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyAbstractFeature"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/feature/AbstractHugeMushroomFeature",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyAbstractHugeMushroomFeature"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/feature/HugeBrownMushroomFeature",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyHugeBrownMushroomFeature"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/feature/HugeRedMushroomFeature",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyHugeRedMushroomFeature"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/feature/MonsterRoomFeature",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyMonsterRoomFeature"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/feature/BlockPileFeature",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyBlockPileFeature"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/feature/LakeFeature",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyLakeFeature"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/feature/OreFeature",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyOreFeature"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/LiquidBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyLiquidBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/carver/WorldCarver",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyAbstractWorldCarver"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/carver/CaveWorldCarver",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyCaveWorldCarver"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/carver/NetherWorldCarver",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyNetherWorldCarver"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/carver/CanyonWorldCarver",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyCanyonWorldCarver"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/feature/stateproviders/NoiseProvider",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyNoiseProvider"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/storage/loot/functions/LootItemConditionalFunction",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyLootItemConditionalFunction"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/item/enchantment/Enchantment",
                    "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacyEnchantment"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/MushroomBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyMushroomBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/AbstractCauldronBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyAbstractCauldronBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/SaplingBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacySaplingBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/SandBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacySandBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/ButtonBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyButtonBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/FenceGateBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyFenceGateBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/TrapDoorBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyTrapDoorBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/DoorBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyDoorBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/PressurePlateBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyPressurePlateBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/FlowerBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyFlowerBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/StandingSignBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyStandingSignBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/WallSignBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyWallSignBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/CeilingHangingSignBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyCeilingHangingSignBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/WallHangingSignBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyWallHangingSignBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/block/StairBlock",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyStairBlock"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/item/MobBucketItem",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyMobBucketItem"
            ),
            java.util.Map.entry(
                    "net/minecraft/core/particles/ParticleType",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyParticleType"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/item/StandingAndWallBlockItem",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyStandingAndWallBlockItem"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/structure/templatesystem/StructureProcessor",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyAbstractStructureProcessor"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/placement/PlacementModifier",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyAbstractPlacementModifier"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/item/SpawnEggItem",
                    "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacySpawnEggItem"
            ),
            java.util.Map.entry(
                    "net/minecraft/client/renderer/entity/layers/HumanoidArmorLayer",
                    "io/github/mcbridge/shim/mc/LegacyClientShims$LegacyHumanoidArmorLayer"
            ),
            java.util.Map.entry(
                    "net/minecraft/client/renderer/entity/layers/CapeLayer",
                    "io/github/mcbridge/shim/mc/LegacyClientShims$LegacyCapeLayer"
            ),
            java.util.Map.entry(
                    "net/minecraft/core/dispenser/ProjectileDispenseBehavior",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$AbstractProjectileDispenseBehavior"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/structure/placement/StructurePlacement",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyAbstractStructurePlacement"
            ),
            java.util.Map.entry(
                    "net/minecraft/util/valueproviders/IntProvider",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyAbstractIntProvider"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/saveddata/maps/MapDecoration",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyAbstractMapDecoration"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/biome/BiomeSource",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyBiomeSource"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/entity/ai/goal/RangedCrossbowAttackGoal",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyRangedCrossbowAttackGoal"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/entity/ai/goal/FollowOwnerGoal",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyFollowOwnerGoal"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/entity/ai/goal/TemptGoal",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyTemptGoal"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/entity/ai/goal/MeleeAttackGoal",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyMeleeAttackGoal"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/entity/ai/goal/target/NearestAttackableTargetGoal",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyNearestAttackableTargetGoal"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/entity/ai/goal/target/NonTameRandomTargetGoal",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyNonTameRandomTargetGoal"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/entity/npc/villager/Villager",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyVillager"
            ),
            java.util.Map.entry(
                    "net/minecraft/server/level/ServerBossEvent",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyServerBossEvent"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/entity/projectile/throwableitemprojectile/ThrowableItemProjectile",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyThrowableItemProjectile"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/entity/projectile/arrow/AbstractArrow",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyAbstractArrow"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/entity/projectile/hurtingprojectile/Fireball",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyFireball"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/entity/vehicle/boat/Boat",
                    "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyBoat"
            ),
            java.util.Map.entry(
                    "net/minecraft/client/renderer/texture/DynamicTexture",
                    "io/github/mcbridge/shim/mc/LegacyClientShims$LegacyDynamicTexture"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/item/crafting/CustomRecipe",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyCustomRecipe"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyFoliagePlacer"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyTrunkPlacer"
            ),
            java.util.Map.entry(
                    "net/minecraft/world/level/levelgen/feature/rootplacers/RootPlacer",
                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyRootPlacer"
            )
    );

    private static boolean isLegacyRecordFieldAccess(int opcode, String owner, String name, String desc) {
        if (opcode != Opcodes.GETFIELD) {
            return false;
        }
        if (("net/minecraft/world/level/ChunkPos".equals(owner) || "net/minecraft/server/level/ColumnPos".equals(owner))
                && ("x".equals(name) || "z".equals(name))
                && "I".equals(desc)) {
            return true;
        }
        return "net/minecraft/world/entity/EntityDimensions".equals(owner)
                && ("width".equals(name) || "height".equals(name))
                && "F".equals(desc);
    }

    private static boolean shouldRewriteAdaptedSuperFields(String adaptedSuperOrigin) {
        return "net/minecraft/world/entity/ai/goal/RangedCrossbowAttackGoal".equals(adaptedSuperOrigin)
                || "net/minecraft/world/level/levelgen/carver/WorldCarver".equals(adaptedSuperOrigin)
                || "net/minecraft/world/level/levelgen/carver/CaveWorldCarver".equals(adaptedSuperOrigin)
                || "net/minecraft/world/level/levelgen/carver/NetherWorldCarver".equals(adaptedSuperOrigin)
                || "net/minecraft/world/level/levelgen/carver/CanyonWorldCarver".equals(adaptedSuperOrigin);
    }

    private static boolean shouldWidenFeatureOverride(String adaptedSuperOrigin, String methodName, String methodDesc) {
        if (adaptedSuperOrigin == null) {
            return false;
        }
        if ("net/minecraft/world/item/enchantment/Enchantment".equals(adaptedSuperOrigin)) {
            return "checkCompatibility".equals(methodName);
        }
        if (!adaptedSuperOrigin.endsWith("Feature")) {
            return false;
        }
        return ("getTreeRadiusForHeight".equals(methodName) && "(IIII)I".equals(methodDesc))
                || ("getTreeHeight".equals(methodName) && "(Lnet/minecraft/util/RandomSource;)I".equals(methodDesc))
                || "place".equals(methodName);
    }

    private static boolean isRemovedBlockCodecHelper(
            int opcode,
            String owner,
            String name,
            String desc,
            ClassHierarchyIndex hierarchy
    ) {
        if (opcode != Opcodes.INVOKESTATIC || owner == null || owner.startsWith("io/github/mcbridge/")) {
            return false;
        }
        if ("propertiesCodec".equals(name) && "()Lcom/mojang/serialization/codecs/RecordCodecBuilder;".equals(desc)) {
            return !isStructureHierarchy(owner, hierarchy);
        }
        if ("simpleCodec".equals(name) && "(Ljava/util/function/Function;)Lcom/mojang/serialization/MapCodec;".equals(desc)) {
            return !isStructureHierarchy(owner, hierarchy);
        }
        return false;
    }

    private static boolean isStructureHierarchy(String owner, ClassHierarchyIndex hierarchy) {
        if (owner == null) {
            return false;
        }
        if (owner.startsWith("net/minecraft/world/level/levelgen/structure/")) {
            return true;
        }
        return hierarchy != null && hierarchy.hasAncestorPrefix(owner, "net/minecraft/world/level/levelgen/structure/");
    }

    private static boolean isPlayerModelHierarchyOwner(String owner, ClassHierarchyIndex hierarchy) {
        if (owner == null) {
            return false;
        }
        return "net/minecraft/client/model/player/PlayerModel".equals(owner)
                || "net/minecraft/client/model/PlayerModel".equals(owner)
                || (hierarchy != null && hierarchy.isAssignableFrom("net/minecraft/client/model/player/PlayerModel", owner));
    }

    private static boolean isEntityModelHierarchyOwner(String owner, ClassHierarchyIndex hierarchy) {
        if (owner == null) {
            return false;
        }
        return "net/minecraft/client/model/EntityModel".equals(owner)
                || "io/github/mcbridge/shim/mc/LegacyClientShims$LegacyEntityModel".equals(owner)
                || (hierarchy != null && (
                        hierarchy.isAssignableFrom("net/minecraft/client/model/EntityModel", owner)
                        || hierarchy.isAssignableFrom("io/github/mcbridge/shim/mc/LegacyClientShims$LegacyEntityModel", owner)
                ));
    }

    private static EntityFieldRedirect resolveEntityModelFieldRedirect(
            int opcode,
            String owner,
            String fName,
            String fDesc,
            ClassHierarchyIndex hierarchy
    ) {
        if ((opcode != Opcodes.GETFIELD && opcode != Opcodes.PUTFIELD)
                || !isEntityModelHierarchyOwner(owner, hierarchy)) {
            return null;
        }
        boolean isGet = (opcode == Opcodes.GETFIELD);
        String cs = "io/github/mcbridge/shim/mc/LegacyClientShims";
        if ("Z".equals(fDesc) && ("young".equals(fName) || "f_102610_".equals(fName) || "field_3448".equals(fName))) {
            return new EntityFieldRedirect(cs, isGet ? "getEntityModelYoung" : "setEntityModelYoung",
                    isGet ? "(Ljava/lang/Object;)Z" : "(Ljava/lang/Object;Z)V");
        }
        if ("Z".equals(fDesc) && ("riding".equals(fName) || "f_102609_".equals(fName) || "field_3449".equals(fName))) {
            return new EntityFieldRedirect(cs, isGet ? "getEntityModelRiding" : "setEntityModelRiding",
                    isGet ? "(Ljava/lang/Object;)Z" : "(Ljava/lang/Object;Z)V");
        }
        if ("F".equals(fDesc) && ("attackTime".equals(fName) || "f_102608_".equals(fName) || "field_3447".equals(fName))) {
            return new EntityFieldRedirect(cs, isGet ? "getEntityModelAttackTime" : "setEntityModelAttackTime",
                    isGet ? "(Ljava/lang/Object;)F" : "(Ljava/lang/Object;F)V");
        }
        if ("Z".equals(fDesc) && ("crouching".equals(fName) || "f_102817_".equals(fName) || "field_3396".equals(fName))) {
            return new EntityFieldRedirect(cs, isGet ? "getEntityModelCrouching" : "setEntityModelCrouching",
                    isGet ? "(Ljava/lang/Object;)Z" : "(Ljava/lang/Object;Z)V");
        }
        if ("F".equals(fDesc) && ("swimAmount".equals(fName) || "f_102818_".equals(fName) || "field_3400".equals(fName))) {
            return new EntityFieldRedirect(cs, isGet ? "getEntityModelSwimAmount" : "setEntityModelSwimAmount",
                    isGet ? "(Ljava/lang/Object;)F" : "(Ljava/lang/Object;F)V");
        }
        String armPoseDesc = "Lnet/minecraft/client/model/HumanoidModel$ArmPose;";
        if (armPoseDesc.equals(fDesc) && ("leftArmPose".equals(fName) || "f_102815_".equals(fName) || "field_3395".equals(fName))) {
            return new EntityFieldRedirect(cs, isGet ? "getEntityModelLeftArmPose" : "setEntityModelLeftArmPose",
                    isGet ? "(Ljava/lang/Object;)" + armPoseDesc : "(Ljava/lang/Object;" + armPoseDesc + ")V");
        }
        if (armPoseDesc.equals(fDesc) && ("rightArmPose".equals(fName) || "f_102816_".equals(fName) || "field_3399".equals(fName))) {
            return new EntityFieldRedirect(cs, isGet ? "getEntityModelRightArmPose" : "setEntityModelRightArmPose",
                    isGet ? "(Ljava/lang/Object;)" + armPoseDesc : "(Ljava/lang/Object;" + armPoseDesc + ")V");
        }
        return null;
    }

    private static boolean isEntityRenderStateHierarchyOwner(String owner, ClassHierarchyIndex hierarchy) {
        if (owner == null) {
            return false;
        }
        return "net/minecraft/client/renderer/entity/state/EntityRenderState".equals(owner)
                || (hierarchy != null && hierarchy.isAssignableFrom(
                        "net/minecraft/client/renderer/entity/state/EntityRenderState", owner));
    }

    private static boolean isArmedEntityRenderStateHierarchyOwner(String owner, ClassHierarchyIndex hierarchy) {
        if (owner == null) {
            return false;
        }
        return "net/minecraft/client/renderer/entity/state/ArmedEntityRenderState".equals(owner)
                || "net/minecraft/client/renderer/entity/state/HumanoidRenderState".equals(owner)
                || (hierarchy != null && (
                        hierarchy.isAssignableFrom("net/minecraft/client/renderer/entity/state/ArmedEntityRenderState", owner)
                        || hierarchy.isAssignableFrom("net/minecraft/client/renderer/entity/state/HumanoidRenderState", owner)
                ));
    }

    private static boolean isGuiHierarchyOwner(String owner, ClassHierarchyIndex hierarchy) {
        if (owner == null) {
            return false;
        }
        return "net/minecraft/client/gui/Gui".equals(owner)
                || (hierarchy != null && hierarchy.isAssignableFrom("net/minecraft/client/gui/Gui", owner));
    }

    private static EntityFieldRedirect resolveEntityRenderStateFieldRedirect(
            int opcode,
            String owner,
            String fName,
            String fDesc,
            ClassHierarchyIndex hierarchy
    ) {
        if (opcode != Opcodes.GETFIELD && opcode != Opcodes.PUTFIELD) {
            return null;
        }
        boolean isGet = (opcode == Opcodes.GETFIELD);
        String cs = "io/github/mcbridge/shim/mc/LegacyClientShims";
        if (isArmedEntityRenderStateHierarchyOwner(owner, hierarchy)) {
            if ("F".equals(fDesc) && "attackTime".equals(fName)) {
                return new EntityFieldRedirect(cs, isGet ? "getRenderStateAttackTime" : "setRenderStateAttackTime",
                        isGet ? "(Ljava/lang/Object;)F" : "(Ljava/lang/Object;F)V");
            }
            String armDesc = "Lnet/minecraft/world/entity/HumanoidArm;";
            if (armDesc.equals(fDesc) && "attackArm".equals(fName)) {
                return new EntityFieldRedirect(cs, isGet ? "getRenderStateAttackArm" : "setRenderStateAttackArm",
                        isGet ? "(Ljava/lang/Object;)" + armDesc : "(Ljava/lang/Object;" + armDesc + ")V");
            }
            String swingTypeDesc = "Lnet/minecraft/world/item/SwingAnimationType;";
            if (swingTypeDesc.equals(fDesc) && "swingAnimationType".equals(fName)) {
                return new EntityFieldRedirect(cs, isGet ? "getRenderStateSwingAnimationType" : "setRenderStateSwingAnimationType",
                        isGet ? "(Ljava/lang/Object;)" + swingTypeDesc : "(Ljava/lang/Object;" + swingTypeDesc + ")V");
            }
        }
        if (isEntityRenderStateHierarchyOwner(owner, hierarchy)
                && "F".equals(fDesc) && "partialTick".equals(fName)) {
            return new EntityFieldRedirect(cs, isGet ? "getRenderStatePartialTick" : "setRenderStatePartialTick",
                    isGet ? "(Ljava/lang/Object;)F" : "(Ljava/lang/Object;F)V");
        }
        if (isGuiHierarchyOwner(owner, hierarchy) && "I".equals(fDesc)) {
            if ("leftHeight".equals(fName)) {
                return new EntityFieldRedirect(cs, isGet ? "getGuiLeftHeight" : "setGuiLeftHeight",
                        isGet ? "(Ljava/lang/Object;)I" : "(Ljava/lang/Object;I)V");
            }
            if ("rightHeight".equals(fName)) {
                return new EntityFieldRedirect(cs, isGet ? "getGuiRightHeight" : "setGuiRightHeight",
                        isGet ? "(Ljava/lang/Object;)I" : "(Ljava/lang/Object;I)V");
            }
        }
        return null;
    }

    private static final java.util.Set<String> RENDER_STATE_SHARD_FIELDS = java.util.Set.of(
            "NO_CULL", "CULL",
            "LIGHTMAP", "NO_LIGHTMAP",
            "OVERLAY", "NO_OVERLAY",
            "COLOR_WRITE", "DEPTH_WRITE", "COLOR_DEPTH_WRITE",
            "NO_TRANSPARENCY", "TRANSLUCENT_TRANSPARENCY", "ADDITIVE_TRANSPARENCY",
            "CRUMBLING_TRANSPARENCY", "GLINT_TRANSPARENCY", "LIGHTNING_TRANSPARENCY",
            "NO_DEPTH_TEST", "EQUAL_DEPTH_TEST", "LEQUAL_DEPTH_TEST", "GREATER_DEPTH_TEST",
            "MAIN_TARGET", "OUTLINE_TARGET", "TRANSLUCENT_TARGET", "PARTICLES_TARGET",
            "WEATHER_TARGET", "CLOUDS_TARGET", "ITEM_ENTITY_TARGET",
            "NO_SHADER", "RENDERTYPE_SOLID_SHADER", "RENDERTYPE_CUTOUT_MIPPED_SHADER",
            "RENDERTYPE_CUTOUT_SHADER", "RENDERTYPE_TRANSLUCENT_SHADER",
            "RENDERTYPE_TRANSLUCENT_MOVING_BLOCK_SHADER", "RENDERTYPE_ARMOR_CUTOUT_NO_CULL_SHADER",
            "RENDERTYPE_ENTITY_TRANSLUCENT_SHADER", "RENDERTYPE_ENTITY_TRANSLUCENT_CULL_SHADER",
            "RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER", "RENDERTYPE_ENTITY_CUTOUT_NO_CULL_SHADER",
            "RENDERTYPE_ENTITY_CUTOUT_SHADER", "RENDERTYPE_ENTITY_SOLID_SHADER",
            "RENDERTYPE_ENTITY_DECAL_SHADER", "RENDERTYPE_ENTITY_NO_OUTLINE_SHADER",
            "RENDERTYPE_ENTITY_SHADOW_SHADER", "RENDERTYPE_ENTITY_ALPHA_SHADER",
            "RENDERTYPE_ITEM_ENTITY_TRANSLUCENT_CULL_SHADER", "RENDERTYPE_GLINT_SHADER",
            "RENDERTYPE_GLINT_DIRECT_SHADER", "RENDERTYPE_GLINT_TRANSLUCENT_SHADER",
            "RENDERTYPE_ENTITY_GLINT_SHADER", "RENDERTYPE_ENTITY_GLINT_DIRECT_SHADER",
            "RENDERTYPE_ARMOR_ENTITY_GLINT_SHADER", "RENDERTYPE_EYES_SHADER",
            "RENDERTYPE_ENERGY_SWIRL_SHADER", "RENDERTYPE_BEACON_BEAM_SHADER",
            "RENDERTYPE_END_PORTAL_SHADER", "RENDERTYPE_OUTLINE_SHADER",
            "RENDERTYPE_CRUMBLING_SHADER", "RENDERTYPE_TEXT_SHADER",
            "RENDERTYPE_LINES_SHADER", "RENDERTYPE_LIGHTNING_SHADER",
            "RENDERTYPE_BREEZE_WIND_SHADER", "RENDERTYPE_CLOUDS_SHADER",
            "RENDERTYPE_WATER_MASK_SHADER", "RENDERTYPE_TRIPWIRE_SHADER",
            "RENDERTYPE_END_GATEWAY_SHADER", "RENDERTYPE_LEASH_SHADER",
            "RENDERTYPE_TEXT_BACKGROUND_SHADER", "RENDERTYPE_TEXT_INTENSITY_SHADER",
            "RENDERTYPE_TEXT_SEE_THROUGH_SHADER", "RENDERTYPE_TEXT_BACKGROUND_SEE_THROUGH_SHADER",
            "RENDERTYPE_TEXT_INTENSITY_SEE_THROUGH_SHADER", "RENDERTYPE_GUI_SHADER",
            "RENDERTYPE_GUI_OVERLAY_SHADER", "RENDERTYPE_GUI_TEXT_HIGHLIGHT_SHADER",
            "RENDERTYPE_GUI_GHOST_RECIPE_OVERLAY_SHADER",
            "POSITION_COLOR_SHADER",
            "POSITION_TEX_SHADER", "POSITION_COLOR_TEX_LIGHTMAP_SHADER",
            "VIEW_OFFSET_Z_LAYERING", "NO_LAYERING", "POLYGON_OFFSET_LAYERING",
            "NO_TEXTURE", "NO_TEXTURING", "GLINT_TEXTURING", "ENTITY_GLINT_TEXTURING",
            "BLOCK_SHEET", "BLOCK_SHEET_MIPPED"
    );

    private static boolean isRenderTypeHierarchyOwner(String owner, ClassHierarchyIndex hierarchy) {
        if (owner == null) {
            return false;
        }
        return "net/minecraft/client/renderer/rendertype/RenderType".equals(owner)
                || "net/minecraft/client/renderer/RenderType".equals(owner)
                || "net/minecraft/client/renderer/RenderStateShard".equals(owner)
                || "io/github/mcbridge/shim/mc/LegacyClientShims$RenderStateShard".equals(owner)
                || (hierarchy != null && (hierarchy.isAssignableFrom("net/minecraft/client/renderer/rendertype/RenderType", owner)
                || hierarchy.isAssignableFrom("net/minecraft/client/renderer/RenderType", owner)
                || hierarchy.isAssignableFrom("net/minecraft/client/renderer/RenderStateShard", owner)
                || hierarchy.isAssignableFrom("io/github/mcbridge/shim/mc/LegacyClientShims$RenderStateShard", owner)));
    }

    private static boolean isRenderTypeSubclassField(String owner, String fName, String fDesc, ClassHierarchyIndex hierarchy) {
        return fName != null
                && fDesc != null
                && fDesc.startsWith("Lio/github/mcbridge/shim/mc/LegacyClientShims$RenderStateShard")
                && RENDER_STATE_SHARD_FIELDS.contains(fName)
                && isRenderTypeHierarchyOwner(owner, hierarchy);
    }

    private static boolean isLivingEntityRendererHierarchyOwner(String owner, ClassHierarchyIndex hierarchy) {
        if (owner == null) {
            return false;
        }
        return "net/minecraft/client/renderer/entity/LivingEntityRenderer".equals(owner)
                || (hierarchy != null && hierarchy.isAssignableFrom("net/minecraft/client/renderer/entity/LivingEntityRenderer", owner));
    }

    private record EntityFieldRedirect(String owner, String methodName, String methodDesc) {}

    private static EntityFieldRedirect resolveV57EntityFieldRedirect(
            int opcode,
            String owner,
            String fName,
            String fDesc,
            ClassHierarchyIndex hierarchy
    ) {
        if (opcode != Opcodes.GETFIELD && opcode != Opcodes.PUTFIELD) {
            return null;
        }
        boolean isGet = (opcode == Opcodes.GETFIELD);
        String eb = "io/github/mcbridge/shim/mc/LegacyEntityBridge";
        if ("inGround".equals(fName) && "Z".equals(fDesc) && isArrowHierarchyOwner(owner, hierarchy)) {
            return new EntityFieldRedirect(eb, isGet ? "isArrowInGround" : "setArrowInGround",
                    isGet ? "(Lnet/minecraft/world/entity/Entity;)Z" : "(Lnet/minecraft/world/entity/Entity;Z)V");
        }
        if (!isEntityHierarchyOwner(owner, hierarchy)) {
            return null;
        }
        if ("swinging".equals(fName) && "Z".equals(fDesc) && !isGet) {
            return new EntityFieldRedirect(eb, "setEntitySwinging", "(Lnet/minecraft/world/entity/Entity;Z)V");
        }
        if ("swingTime".equals(fName) && "I".equals(fDesc)) {
            return new EntityFieldRedirect(eb, isGet ? "getSwingTime" : "setSwingTime",
                    isGet ? "(Lnet/minecraft/world/entity/Entity;)I" : "(Lnet/minecraft/world/entity/Entity;I)V");
        }
        if ("swingingArm".equals(fName) && "Lnet/minecraft/world/InteractionHand;".equals(fDesc)) {
            return new EntityFieldRedirect(eb, isGet ? "getSwingingArm" : "setSwingingArm",
                    isGet ? "(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/InteractionHand;"
                          : "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/InteractionHand;)V");
        }
        if ("attackAnim".equals(fName) && "F".equals(fDesc)) {
            return new EntityFieldRedirect(eb, isGet ? "getAttackAnimField" : "setAttackAnimField",
                    isGet ? "(Lnet/minecraft/world/entity/Entity;)F" : "(Lnet/minecraft/world/entity/Entity;F)V");
        }
        if ("oAttackAnim".equals(fName) && "F".equals(fDesc)) {
            return new EntityFieldRedirect(eb, isGet ? "getOAttackAnimField" : "setOAttackAnimField",
                    isGet ? "(Lnet/minecraft/world/entity/Entity;)F" : "(Lnet/minecraft/world/entity/Entity;F)V");
        }
        if ("noCulling".equals(fName) && "Z".equals(fDesc)) {
            return new EntityFieldRedirect(eb, isGet ? "isEntityNoCulling" : "setEntityNoCulling",
                    isGet ? "(Lnet/minecraft/world/entity/Entity;)Z" : "(Lnet/minecraft/world/entity/Entity;Z)V");
        }
        if ("lerpXRot".equals(fName) && "D".equals(fDesc)) {
            return new EntityFieldRedirect(eb, isGet ? "getLerpXRot" : "setLerpXRot",
                    isGet ? "(Lnet/minecraft/world/entity/Entity;)D" : "(Lnet/minecraft/world/entity/Entity;D)V");
        }
        if ("lerpYRot".equals(fName) && "D".equals(fDesc)) {
            return new EntityFieldRedirect(eb, isGet ? "getLerpYRot" : "setLerpYRot",
                    isGet ? "(Lnet/minecraft/world/entity/Entity;)D" : "(Lnet/minecraft/world/entity/Entity;D)V");
        }
        return null;
    }

    private static boolean isArrowHierarchyOwner(String owner, ClassHierarchyIndex hierarchy) {
        if (owner == null) {
            return false;
        }
        return "net/minecraft/world/entity/projectile/arrow/AbstractArrow".equals(owner)
                || "net/minecraft/world/entity/projectile/AbstractArrow".equals(owner)
                || "net/minecraft/world/entity/projectile/Arrow".equals(owner)
                || (hierarchy != null && (
                        hierarchy.isAssignableFrom("net/minecraft/world/entity/projectile/arrow/AbstractArrow", owner)
                        || hierarchy.isAssignableFrom("net/minecraft/world/entity/projectile/AbstractArrow", owner)
                ));
    }

    private static boolean isEntityHierarchyOwner(String owner, ClassHierarchyIndex hierarchy) {
        if (owner == null) {
            return false;
        }
        return owner.startsWith("net/minecraft/world/entity/")
                || owner.startsWith("io/github/mcbridge/shim/mc/LegacyEntityBridge$Legacy")
                || "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge$PartEntity".equals(owner)
                || "io/github/mcbridge/shim/vampirism/LegacyVampirismBridge$VampirismEntity".equals(owner)
                || (hierarchy != null && hierarchy.hasAncestorPrefix(owner, "net/minecraft/world/entity/Entity"));
    }

    private static boolean reachesVanillaEntitySuperWithoutModDecl(
            String owner,
            String name,
            String desc,
            ClassHierarchyIndex hierarchy
    ) {
        if (owner == null) {
            return false;
        }
        if (owner.startsWith("net/minecraft/world/entity/")
                || owner.startsWith("io/github/mcbridge/shim/mc/LegacyEntityBridge$Legacy")
                || "io/github/mcbridge/shim/vampirism/LegacyVampirismBridge$VampirismEntity".equals(owner)) {
            return true;
        }
        if (hierarchy == null) {
            return false;
        }
        java.util.Set<String> visited = new java.util.HashSet<>(8);
        String cur = owner;
        while (cur != null && !"java/lang/Object".equals(cur) && visited.add(cur)) {
            if (cur.startsWith("net/minecraft/world/entity/")
                    || cur.startsWith("io/github/mcbridge/shim/mc/LegacyEntityBridge$Legacy")
                    || "io/github/mcbridge/shim/vampirism/LegacyVampirismBridge$VampirismEntity".equals(cur)) {
                return true;
            }
            if (!BridgeMappingsRegistry.isPlatformOrShimClass(cur) && hierarchy.declaresMethod(cur, name, desc)) {
                return false;
            }
            cur = hierarchy.superOf(cur);
        }
        return false;
    }

    private static boolean isLegacyEntityCall(
            int opcode,
            String owner,
            String name,
            String desc,
            ClassHierarchyIndex hierarchy
    ) {
        if (owner == null) {
            return false;
        }
        if (opcode == Opcodes.INVOKESPECIAL && reachesVanillaEntitySuperWithoutModDecl(owner, name, desc, hierarchy)) {
            if ("defineSynchedData".equals(name) && "()V".equals(desc)) {
                return true;
            }
            if (("addAdditionalSaveData".equals(name) || "readAdditionalSaveData".equals(name))
                    && "(Lnet/minecraft/nbt/CompoundTag;)V".equals(desc)) {
                return true;
            }
        }
        if ("hurt".equals(name) && "(Lnet/minecraft/world/damagesource/DamageSource;F)Z".equals(desc)) {
            return (opcode == Opcodes.INVOKESPECIAL && reachesVanillaEntitySuperWithoutModDecl(owner, name, desc, hierarchy))
                    || (opcode == Opcodes.INVOKEVIRTUAL && !owner.startsWith("io/github/mcbridge/shim/") && isEntityHierarchyOwner(owner, hierarchy));
        }
        if ("gameEvent".equals(name)
                && ("(Lnet/minecraft/world/level/gameevent/GameEvent;)V".equals(desc)
                || "(Lnet/minecraft/world/level/gameevent/GameEvent;Lnet/minecraft/world/entity/Entity;)V".equals(desc))) {
            return !owner.startsWith("io/github/mcbridge/shim/") && isEntityHierarchyOwner(owner, hierarchy);
        }
        return false;
    }

    private static boolean isVanillaNeutralMobAngerCall(int opcode, String owner, String name, String desc) {
        if (opcode == Opcodes.INVOKESPECIAL || opcode == Opcodes.INVOKESTATIC || owner == null || !owner.startsWith("net/minecraft/")) {
            return false;
        }
        return ("getRemainingPersistentAngerTime".equals(name) && "()I".equals(desc))
                || ("setRemainingPersistentAngerTime".equals(name) && "(I)V".equals(desc));
    }

    private static final class BridgeRemapper extends Remapper {
        private final BridgeMappingsRegistry registry;

        BridgeRemapper(BridgeMappingsRegistry registry) {
            super(Opcodes.ASM9);
            this.registry = registry;
        }

        @Override
        public String map(String internalName) {
            return registry.resolveClass(internalName);
        }

        @Override
        public String mapFieldName(String owner, String name, String descriptor) {
            return registry.resolveTinyField(owner, name, descriptor);
        }

        @Override
        public String mapMethodName(String owner, String name, String descriptor) {
            return registry.resolveTinyMethodName(owner, name, descriptor);
        }

        @Override
        public Object mapValue(Object value) {
            if (value instanceof String s && s.contains("L") && s.contains("/") && s.contains(";")) {
                return MixinAndWidenerRewriter.remapTargetString(s, registry);
            }
            return super.mapValue(value);
        }
    }

    private static final class RedirectingClassVisitor extends ClassVisitor {
        private record IndyBridgeSpec(String name, String desc, org.objectweb.asm.Handle target) {}

        private final BridgeMappingsRegistry registry;
        private final ClassHierarchyIndex hierarchy;
        private final boolean isMixinClass;
        private final java.util.List<String> mixinTargets = new java.util.ArrayList<>();
        private final java.util.List<IndyBridgeSpec> indyBridges = new java.util.ArrayList<>();
        private String currentClassName;
        private int currentAccess;
        private String currentSuperName;
        private String adaptedSuperOrigin;
        private String adaptedSuperTarget;
        private boolean hasLegacyDefineSynchedData;
        private boolean hasNewDefineSynchedData;
        private boolean hasLegacyGetRemainingAngerTime;
        private boolean hasNewGetPersistentAngerEndTime;
        private boolean hasLegacySetRemainingAngerTime;
        private boolean hasNewSetPersistentAngerEndTime;
        private boolean hasLegacyGetAngerTargetUuid;
        private boolean hasNewGetAngerTargetRef;
        private boolean hasLegacySetAngerTargetUuid;
        private boolean hasNewSetAngerTargetRef;
        private boolean implementsNeutralMob;
        private boolean hasStaticAutowiredField;
        private boolean sawClinit;

        RedirectingClassVisitor(ClassVisitor next, BridgeMappingsRegistry registry, ClassHierarchyIndex hierarchy, boolean isMixinClass) {
            super(Opcodes.ASM9, next);
            this.registry = registry;
            this.hierarchy = hierarchy;
            this.isMixinClass = isMixinClass;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            this.currentClassName = name;
            this.currentAccess = access;
            String adapted = !isMixinClass && superName != null ? SUPERCLASS_ADAPTERS.get(superName) : null;
            if (adapted != null) {
                this.adaptedSuperOrigin = superName;
                this.adaptedSuperTarget = adapted;
                superName = adapted;
            }
            this.currentSuperName = superName;
            if (interfaces != null) {
                for (int i = 0; i < interfaces.length; i++) {
                    if ("net/minecraft/world/item/crafting/RecipeSerializer".equals(interfaces[i])) {
                        interfaces = interfaces.clone();
                        interfaces[i] = "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyRecipeSerializer";
                    } else if ("net/minecraft/world/entity/NeutralMob".equals(interfaces[i])) {
                        this.implementsNeutralMob = true;
                    }
                }
            }
            if (!this.implementsNeutralMob && !isMixinClass && name != null && hierarchy != null
                    && hierarchy.isAssignableFrom("net/minecraft/world/entity/NeutralMob", name)) {
                this.implementsNeutralMob = true;
            }
            super.visit(version, access, name, signature, superName, interfaces);
        }

        @Override
        public void visitInnerClass(String name, String outerName, String innerName, int access) {
            if (name != null && name.equals(outerName)) {
                return;
            }
            super.visitInnerClass(name, outerName, innerName, access);
        }

        @Override
        public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
            AnnotationVisitor delegate = super.visitAnnotation(descriptor, visible);
            if ("Lorg/spongepowered/asm/mixin/Mixin;".equals(descriptor)) {
                AnnotationVisitor remapping = wrapMixinAnnotation(delegate, descriptor, registry, mixinTargets);
                return collectMixinTargetsVisitor(remapping, mixinTargets, registry);
            }
            return wrapMixinAnnotation(delegate, descriptor, registry, mixinTargets);
        }

        @Override
        public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
            FieldVisitor fv = super.visitField(access, name, descriptor, signature, value);
            if (fv == null) {
                return null;
            }
            boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
            return new FieldVisitor(Opcodes.ASM9, fv) {
                @Override
                public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                    if (isStatic && isStaticAutowiredAnnotation(desc)) {
                        hasStaticAutowiredField = true;
                    }
                    return wrapMixinAnnotation(super.visitAnnotation(desc, visible), desc, registry, mixinTargets);
                }
            };
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
            int effectiveAccess = access;
            String effectiveName = name;
            if ((access & Opcodes.ACC_PROTECTED) != 0 && shouldWidenFeatureOverride(adaptedSuperOrigin, name, descriptor)) {
                effectiveAccess = (access & ~Opcodes.ACC_PROTECTED) | Opcodes.ACC_PUBLIC;
            }
            if ("getDropItem".equals(name)
                    && "()Lnet/minecraft/world/item/Item;".equals(descriptor)
                    && currentClassName != null
                    && !currentClassName.startsWith("net/minecraft/")) {
                effectiveName = "mcbridge$getDropItem";
            }
            if ("defineSynchedData".equals(name)) {
                if ("()V".equals(descriptor)) {
                    hasLegacyDefineSynchedData = true;
                } else if ("(Lnet/minecraft/network/syncher/SynchedEntityData$Builder;)V".equals(descriptor)) {
                    hasNewDefineSynchedData = true;
                }
            } else if ("getRemainingPersistentAngerTime".equals(name) && "()I".equals(descriptor)) {
                hasLegacyGetRemainingAngerTime = true;
            } else if ("getPersistentAngerEndTime".equals(name) && "()J".equals(descriptor)) {
                hasNewGetPersistentAngerEndTime = true;
            } else if ("setRemainingPersistentAngerTime".equals(name) && "(I)V".equals(descriptor)) {
                hasLegacySetRemainingAngerTime = true;
            } else if ("setPersistentAngerEndTime".equals(name) && "(J)V".equals(descriptor)) {
                hasNewSetPersistentAngerEndTime = true;
            } else if ("getPersistentAngerTarget".equals(name)) {
                if ("()Ljava/util/UUID;".equals(descriptor)) {
                    hasLegacyGetAngerTargetUuid = true;
                } else if ("()Lnet/minecraft/world/entity/EntityReference;".equals(descriptor)) {
                    hasNewGetAngerTargetRef = true;
                }
            } else if ("setPersistentAngerTarget".equals(name)) {
                if ("(Ljava/util/UUID;)V".equals(descriptor)) {
                    hasLegacySetAngerTargetUuid = true;
                } else if ("(Lnet/minecraft/world/entity/EntityReference;)V".equals(descriptor)) {
                    hasNewSetAngerTargetRef = true;
                }
            }
            MethodVisitor downstream = super.visitMethod(effectiveAccess, effectiveName, descriptor, signature, exceptions);
            if (downstream == null) {
                return null;
            }
            boolean isClinit = "<clinit>".equals(name) && "()V".equals(descriptor);
            if (isClinit) {
                sawClinit = true;
            }
            return new MethodNode(Opcodes.ASM9, effectiveAccess, name, descriptor, signature, exceptions) {
                private boolean hasConstructorRewrites;
                private int pendingAdaptedSuperNews;

                @Override
                public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                    return wrapMixinAnnotation(super.visitAnnotation(desc, visible), desc, registry, mixinTargets);
                }

                @Override
                public void visitTypeInsn(int opcode, String type) {
                    if (opcode == Opcodes.CHECKCAST && isStrippedAccessorCast(type)) {
                        return;
                    }
                    if (opcode == Opcodes.NEW && adaptedSuperOrigin != null && adaptedSuperOrigin.equals(type)) {
                        pendingAdaptedSuperNews++;
                    }
                    super.visitTypeInsn(opcode, type);
                }

                @Override
                public void visitInsn(int opcode) {
                    if (isClinit && hasStaticAutowiredField && opcode == Opcodes.RETURN && currentClassName != null) {
                        emitBeanContextInjectStatic(this, currentClassName);
                    }
                    if (opcode == Opcodes.ARETURN
                            && descriptor != null
                            && (currentClassName == null || !currentClassName.startsWith("io/github/mcbridge/"))) {
                        if (descriptor.endsWith(")Lnet/minecraft/world/item/enchantment/Enchantment;")) {
                            super.visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems",
                                    "asVanillaEnchantment",
                                    "(Ljava/lang/Object;)Lnet/minecraft/world/item/enchantment/Enchantment;",
                                    false
                            );
                        } else if (descriptor.endsWith(")Lnet/minecraft/world/item/crafting/RecipeSerializer;")) {
                            super.visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge",
                                    "asVanillaRecipeSerializer",
                                    "(Ljava/lang/Object;)Lnet/minecraft/world/item/crafting/RecipeSerializer;",
                                    false
                            );
                        }
                    }
                    super.visitInsn(opcode);
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String mName, String mDesc, boolean isInterface) {
                    // A static RNG shared by creative-tab/render threads trips LegacyRandomSource's
                    // ThreadingDetector in MC 26.x. Static initializers are exactly the shared case.
                    if (isClinit
                            && opcode == Opcodes.INVOKESTATIC
                            && "net/minecraft/util/RandomSource".equals(owner)
                            && "create".equals(mName)
                            && "()Lnet/minecraft/util/RandomSource;".equals(mDesc)
                            && (currentClassName == null || !currentClassName.startsWith("io/github/mcbridge/"))) {
                        super.visitMethodInsn(opcode, owner, "createThreadSafe", mDesc, true);
                        return;
                    }
                    if (adaptedSuperOrigin != null
                            && opcode == Opcodes.INVOKESPECIAL
                            && adaptedSuperOrigin.equals(owner)) {
                        if ("<init>".equals(mName)) {
                            if (pendingAdaptedSuperNews > 0) {
                                pendingAdaptedSuperNews--;
                            } else if ("<init>".equals(name)) {
                                super.visitMethodInsn(opcode, adaptedSuperTarget, mName, mDesc, false);
                                return;
                            }
                        } else {
                            BridgeMappingsRegistry.MethodRedirect superRedir =
                                    registry.resolveMethodRedirect(adaptedSuperTarget, mName, mDesc, opcode, hierarchy);
                            if (superRedir != null && superRedir.opcode() == Opcodes.INVOKESTATIC) {
                                emitNormalizedMethodInsn(
                                        superRedir.opcode(),
                                        superRedir.owner(),
                                        superRedir.name(),
                                        superRedir.desc(),
                                        superRedir.isInterface()
                                );
                                return;
                            }
                            super.visitMethodInsn(opcode, adaptedSuperTarget, mName, mDesc, false);
                            return;
                        }
                    }
                    if ((opcode == Opcodes.INVOKEVIRTUAL || opcode == Opcodes.INVOKEINTERFACE)
                            && "net/minecraft/world/level/levelgen/feature/Feature".equals(owner)
                            && ("setBlock".equals(mName) || "safeSetBlock".equals(mName)
                            || "markAboveForPostProcessing".equals(mName) || "codec".equals(mName))) {
                        super.visitMethodInsn(Opcodes.INVOKEINTERFACE, owner, mName, mDesc, true);
                        return;
                    }
                    BridgeMappingsRegistry.MethodRedirect redir = registry.resolveMethodRedirect(owner, mName, mDesc, opcode, hierarchy);
                    if (redir != null && ( !"io/github/mcbridge/shim/mc/LegacyCitadelSavedDataBridge".equals(redir.owner())
                            || "com/github/alexthe666/citadel/server/world/CitadelServerData".equals(currentClassName))) {
                        emitNormalizedMethodInsn(redir.opcode(), redir.owner(), redir.name(), redir.desc(), redir.isInterface());
                        return;
                    }
                    if (isVanillaNeutralMobAngerCall(opcode, owner, mName, mDesc)) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyEntityBridge",
                                "getRemainingPersistentAngerTime".equals(mName)
                                        ? "neutralGetRemainingAngerTime"
                                        : "neutralSetRemainingAngerTime",
                                "getRemainingPersistentAngerTime".equals(mName)
                                        ? "(Lnet/minecraft/world/entity/NeutralMob;)I"
                                        : "(Lnet/minecraft/world/entity/NeutralMob;I)V",
                                false
                        );
                        return;
                    }
                    if (isRemovedBlockCodecHelper(opcode, owner, mName, mDesc, hierarchy)) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge",
                                mName,
                                mDesc,
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.INVOKESTATIC
                            && "isEntityUpsideDown".equals(mName)
                            && "(Lnet/minecraft/world/entity/LivingEntity;)Z".equals(mDesc)
                            && isLivingEntityRendererHierarchyOwner(owner, hierarchy)) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyClientShims",
                                "isEntityUpsideDown",
                                "(Lnet/minecraft/world/entity/LivingEntity;)Z",
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.INVOKESTATIC
                            && "commonFields".equals(mName)
                            && "(Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;)Lcom/mojang/datafixers/Products$P1;".equals(mDesc)
                            && ("net/minecraft/world/level/storage/loot/functions/LootItemConditionalFunction".equals(owner)
                                    || "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyLootItemConditionalFunction".equals(owner)
                                    || "net/minecraft/world/level/storage/loot/functions/LootItemConditionalFunction".equals(adaptedSuperOrigin)
                                    || (hierarchy != null && hierarchy.hasAncestorPrefix(owner, "net/minecraft/world/level/storage/loot/functions/LootItemConditionalFunction")))) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyLootItemConditionalFunction",
                                "legacyCommonFields",
                                mDesc,
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.INVOKESPECIAL
                            && reachesVanillaEntitySuperWithoutModDecl(owner, mName, mDesc, hierarchy)) {
                        if ("defineSynchedData".equals(mName) && "()V".equals(mDesc)) {
                            super.visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    "io/github/mcbridge/shim/mc/LegacyEntityBridge",
                                    "noopDefineSynchedData",
                                    "(Lnet/minecraft/world/entity/Entity;)V",
                                    false
                            );
                            return;
                        }
                        if (("addAdditionalSaveData".equals(mName) || "readAdditionalSaveData".equals(mName))
                                && "(Lnet/minecraft/nbt/CompoundTag;)V".equals(mDesc)) {
                            super.visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    "io/github/mcbridge/shim/mc/LegacyEntityBridge",
                                    "noopSaveData",
                                    "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/nbt/CompoundTag;)V",
                                    false
                            );
                            return;
                        }
                    }
                    if ("hurt".equals(mName)
                            && "(Lnet/minecraft/world/damagesource/DamageSource;F)Z".equals(mDesc)
                            && owner != null
                            && ((opcode == Opcodes.INVOKESPECIAL && reachesVanillaEntitySuperWithoutModDecl(owner, mName, mDesc, hierarchy))
                            || (opcode == Opcodes.INVOKEVIRTUAL && !owner.startsWith("io/github/mcbridge/shim/") && isEntityHierarchyOwner(owner, hierarchy)))) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyEntityBridge",
                                "hurtEntity",
                                "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;F)Z",
                                false
                        );
                        return;
                    }
                    if ("gameEvent".equals(mName)
                            && mDesc != null
                            && ("(Lnet/minecraft/world/level/gameevent/GameEvent;)V".equals(mDesc)
                            || "(Lnet/minecraft/world/level/gameevent/GameEvent;Lnet/minecraft/world/entity/Entity;)V".equals(mDesc))
                            && owner != null
                            && !owner.startsWith("io/github/mcbridge/shim/")
                            && isEntityHierarchyOwner(owner, hierarchy)) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyEntityBridge",
                                "entityGameEvent",
                                "(Lnet/minecraft/world/entity/Entity;" + mDesc.substring(1),
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.INVOKESPECIAL && "<init>".equals(mName)
                            && registry.resolveConstructorFactory(owner, mDesc) != null) {
                        hasConstructorRewrites = true;
                    }
                    emitNormalizedMethodInsn(opcode, owner, mName, mDesc, isInterface);
                }

                private void emitNormalizedMethodInsn(int op, String own, String nm, String ds, boolean itf) {
                    int effectiveOpcode = op;
                    boolean effectiveIface = itf;
                    if (op == Opcodes.INVOKEINTERFACE && "io/github/mcbridge/shim/fabric/LegacyFuelRegistryBridge".equals(own)) {
                        effectiveOpcode = Opcodes.INVOKEVIRTUAL;
                        effectiveIface = false;
                    }
                    Boolean ownerIsIface = hierarchy != null ? hierarchy.isInterfaceOrNull(own) : null;
                    if (ownerIsIface != null) {
                        if (effectiveOpcode == Opcodes.INVOKEINTERFACE && !ownerIsIface) {
                            effectiveOpcode = Opcodes.INVOKEVIRTUAL;
                            effectiveIface = false;
                        } else if (effectiveOpcode == Opcodes.INVOKEVIRTUAL && ownerIsIface && !isJavaObjectMethod(nm, ds)) {
                            effectiveOpcode = Opcodes.INVOKEINTERFACE;
                            effectiveIface = true;
                        } else if (effectiveOpcode == Opcodes.INVOKESTATIC && effectiveIface != ownerIsIface) {
                            effectiveIface = ownerIsIface;
                        }
                    }
                    super.visitMethodInsn(effectiveOpcode, own, nm, ds, effectiveIface);
                }

                @Override
                public void visitInvokeDynamicInsn(String indyName, String indyDesc, org.objectweb.asm.Handle bsm, Object... bsmArgs) {
                    String effectiveIndyName = indyName;
                    String effectiveIndyDesc = indyDesc;
                    String procTypeDesc = "Lio/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$StructureProcessorType;";
                    if ("codec".equals(indyName)
                            && indyDesc != null
                            && indyDesc.endsWith(")" + procTypeDesc)
                            && bsmArgs != null
                            && bsmArgs.length >= 1
                            && bsmArgs[0] instanceof Type samType
                            && "()Lcom/mojang/serialization/Codec;".equals(samType.getDescriptor())) {
                        effectiveIndyName = "legacyCodec";
                        effectiveIndyDesc = indyDesc.substring(0, indyDesc.length() - procTypeDesc.length())
                                + "Lio/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyCodecStructureProcessorType;";
                    }
                    org.objectweb.asm.Handle effectiveBsm = remapMethodRedirectHandle(bsm, registry, hierarchy);
                    Object[] effectiveArgs = bsmArgs;
                    if (bsmArgs != null) {
                        for (int i = 0; i < bsmArgs.length; i++) {
                            if (bsmArgs[i] instanceof org.objectweb.asm.Handle h) {
                                org.objectweb.asm.Handle rh = remapMethodRedirectHandle(h, registry, hierarchy);
                                if (rh != h) {
                                    if (effectiveArgs == bsmArgs) {
                                        effectiveArgs = bsmArgs.clone();
                                    }
                                    effectiveArgs[i] = rh;
                                }
                            }
                        }
                    }
                    if (currentClassName != null
                            && effectiveBsm != null
                            && "java/lang/invoke/LambdaMetafactory".equals(effectiveBsm.getOwner())
                            && ("metafactory".equals(effectiveBsm.getName()) || "altMetafactory".equals(effectiveBsm.getName()))
                            && effectiveArgs != null
                            && effectiveArgs.length >= 3
                            && effectiveArgs[1] instanceof org.objectweb.asm.Handle implHandle
                            && implHandle.getTag() == Opcodes.H_INVOKESTATIC) {
                        Type[] indyArgs = Type.getArgumentTypes(effectiveIndyDesc);
                        Type[] implArgs = Type.getArgumentTypes(implHandle.getDesc());
                        if (indyArgs.length > 0 && indyArgs.length <= implArgs.length) {
                            boolean hasMismatch = false;
                            boolean refCompatible = true;
                            for (int k = 0; k < indyArgs.length; k++) {
                                if (!indyArgs[k].equals(implArgs[k])) {
                                    hasMismatch = true;
                                    int indySort = indyArgs[k].getSort();
                                    int implSort = implArgs[k].getSort();
                                    if ((indySort != Type.OBJECT && indySort != Type.ARRAY)
                                            || (implSort != Type.OBJECT && implSort != Type.ARRAY)) {
                                        refCompatible = false;
                                        break;
                                    }
                                }
                            }
                            if (hasMismatch && refCompatible) {
                                Type[] bridgeArgs = implArgs.clone();
                                System.arraycopy(indyArgs, 0, bridgeArgs, 0, indyArgs.length);
                                Type implRet = Type.getReturnType(implHandle.getDesc());
                                String bridgeDesc = Type.getMethodDescriptor(implRet, bridgeArgs);
                                String bridgeName = "mcbridge$indy$" + indyBridges.size();
                                indyBridges.add(new IndyBridgeSpec(bridgeName, bridgeDesc, implHandle));
                                if (effectiveArgs == bsmArgs) {
                                    effectiveArgs = bsmArgs.clone();
                                }
                                boolean curIsIface = (currentAccess & Opcodes.ACC_INTERFACE) != 0;
                                effectiveArgs[1] = new org.objectweb.asm.Handle(
                                        Opcodes.H_INVOKESTATIC,
                                        currentClassName,
                                        bridgeName,
                                        bridgeDesc,
                                        curIsIface
                                );
                            }
                        }
                    }
                    super.visitInvokeDynamicInsn(effectiveIndyName, effectiveIndyDesc, effectiveBsm, effectiveArgs);
                }

                @Override
                public void visitFieldInsn(int opcode, String owner, String fName, String fDesc) {
                    BridgeMappingsRegistry.FieldRedirect redir = registry.resolveFieldRedirect(owner, fName, fDesc, hierarchy);
                    if (redir != null) {
                        super.visitFieldInsn(opcode, redir.owner(), redir.name(), redir.desc());
                        return;
                    }
                    if (shouldRewriteAdaptedSuperFields(adaptedSuperOrigin) && adaptedSuperOrigin.equals(owner)) {
                        super.visitFieldInsn(opcode, adaptedSuperTarget, fName, fDesc);
                        return;
                    }
                    if (("hurtMarked".equals(fName) || "hasImpulse".equals(fName))
                            && "Z".equals(fDesc)
                            && owner != null
                            && (owner.startsWith("net/minecraft/world/entity/")
                            || (hierarchy != null && hierarchy.hasAncestorPrefix(owner, "net/minecraft/world/entity/Entity")))) {
                        super.visitFieldInsn(opcode, owner, "needsSync", "Z");
                        return;
                    }
                    if (opcode == Opcodes.GETFIELD
                            && "net/minecraft/world/level/block/FenceGateBlock".equals(owner)
                            && "Lnet/minecraft/sounds/SoundEvent;".equals(fDesc)
                            && ("openSound".equals(fName) || "closeSound".equals(fName))) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyEntityBridge",
                                "openSound".equals(fName) ? "getFenceGateOpenSound" : "getFenceGateCloseSound",
                                "(Lnet/minecraft/world/level/block/FenceGateBlock;)Lnet/minecraft/sounds/SoundEvent;",
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && "net/minecraft/sounds/SoundEvents".equals(owner)
                            && "Lnet/minecraft/sounds/SoundEvent;".equals(fDesc)) {
                        super.visitLdcInsn(fName);
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge",
                                "resolveSoundEventField",
                                "(Ljava/lang/String;)Lnet/minecraft/sounds/SoundEvent;",
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && "net/minecraft/world/item/enchantment/Enchantments".equals(owner)
                            && "Lnet/minecraft/world/item/enchantment/Enchantment;".equals(fDesc)) {
                        super.visitLdcInsn(fName);
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems",
                                "resolveEnchantmentField",
                                "(Ljava/lang/String;)Lnet/minecraft/world/item/enchantment/Enchantment;",
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && "net/minecraft/core/cauldron/CauldronInteraction".equals(owner)
                            && "Ljava/util/Map;".equals(fDesc)) {
                        super.visitLdcInsn(fName);
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge",
                                "resolveCauldronMap",
                                "(Ljava/lang/String;)Ljava/util/Map;",
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && "net/minecraft/world/level/block/ComposterBlock".equals(owner)
                            && "Lit/unimi/dsi/fastutil/objects/Object2FloatMap;".equals(fDesc)
                            && ("COMPOSTABLES".equals(fName) || "field_17566".equals(fName) || "f_51914_".equals(fName))) {
                        super.visitFieldInsn(
                                Opcodes.GETSTATIC,
                                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge",
                                "COMPOSTABLES",
                                "Lit/unimi/dsi/fastutil/objects/Object2FloatMap;"
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && "net/minecraft/core/cauldron/CauldronInteraction".equals(owner)
                            && "Lnet/minecraft/core/cauldron/CauldronInteraction;".equals(fDesc)) {
                        super.visitLdcInsn(fName);
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge",
                                "resolveCauldronInteraction",
                                "(Ljava/lang/String;)Lnet/minecraft/core/cauldron/CauldronInteraction;",
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && "net/minecraft/world/effect/MobEffects".equals(owner)
                            && "Lnet/minecraft/world/effect/MobEffect;".equals(fDesc)) {
                        super.visitLdcInsn(fName);
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge",
                                "resolveMobEffectField",
                                "(Ljava/lang/String;)Lnet/minecraft/world/effect/MobEffect;",
                                false
                        );
                        return;
                    }
                    if ((opcode == Opcodes.GETFIELD || opcode == Opcodes.PUTFIELD)
                            && "net/minecraft/client/Minecraft".equals(owner)) {
                        if ("Lnet/minecraft/client/gui/screens/Screen;".equals(fDesc)
                                && ("screen".equals(fName) || "field_1755".equals(fName) || "f_91080_".equals(fName))) {
                            super.visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    "io/github/mcbridge/shim/mc/LegacyClientShims",
                                    opcode == Opcodes.GETFIELD ? "getScreen" : "setScreen",
                                    opcode == Opcodes.GETFIELD
                                            ? "(Lnet/minecraft/client/Minecraft;)Lnet/minecraft/client/gui/screens/Screen;"
                                            : "(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/gui/screens/Screen;)V",
                                    false
                            );
                            return;
                        }
                        if ("Lnet/minecraft/client/gui/screens/Overlay;".equals(fDesc)
                                && ("overlay".equals(fName) || "field_18174".equals(fName) || "f_91081_".equals(fName))) {
                            super.visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    "io/github/mcbridge/shim/mc/LegacyClientShims",
                                    opcode == Opcodes.GETFIELD ? "getOverlay" : "setOverlay",
                                    opcode == Opcodes.GETFIELD
                                            ? "(Lnet/minecraft/client/Minecraft;)Lnet/minecraft/client/gui/screens/Overlay;"
                                            : "(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/gui/screens/Overlay;)V",
                                    false
                            );
                            return;
                        }
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && "net/minecraft/client/model/geom/ModelLayers".equals(owner)
                            && "Lnet/minecraft/client/model/geom/ModelLayerLocation;".equals(fDesc)
                            && fName != null
                            && (fName.endsWith("_INNER_ARMOR") || fName.endsWith("_OUTER_ARMOR"))) {
                        super.visitLdcInsn(fName);
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyClientShims",
                                "resolveArmorModelLayer",
                                "(Ljava/lang/String;)Lnet/minecraft/client/model/geom/ModelLayerLocation;",
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && "net/minecraft/world/item/alchemy/Potions".equals(owner)) {
                        if ("Lnet/minecraft/world/item/alchemy/Potion;".equals(fDesc)) {
                            super.visitLdcInsn(fName);
                            super.visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge",
                                    "resolvePotionField",
                                    "(Ljava/lang/String;)Lnet/minecraft/world/item/alchemy/Potion;",
                                    false
                            );
                            return;
                        }
                        if ("Lnet/minecraft/core/Holder$Reference;".equals(fDesc)) {
                            super.visitLdcInsn(fName);
                            super.visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge",
                                    "resolvePotionHolderReference",
                                    "(Ljava/lang/String;)Lnet/minecraft/core/Holder$Reference;",
                                    false
                            );
                            return;
                        }
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && "net/minecraft/world/entity/ai/attributes/Attributes".equals(owner)
                            && "Lnet/minecraft/world/entity/ai/attributes/Attribute;".equals(fDesc)) {
                        super.visitLdcInsn(fName);
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge",
                                "resolveAttributeField",
                                "(Ljava/lang/String;)Lnet/minecraft/world/entity/ai/attributes/Attribute;",
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && "Ljava/util/UUID;".equals(fDesc)
                            && ("BASE_ATTACK_DAMAGE_UUID".equals(fName)
                            || "BASE_ATTACK_SPEED_UUID".equals(fName)
                            || "f_41374_".equals(fName)
                            || "f_41375_".equals(fName)
                            || "field_8006".equals(fName)
                            || "field_8001".equals(fName))) {
                        super.visitLdcInsn(fName);
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems",
                                "resolveBaseAttributeUuid",
                                "(Ljava/lang/String;)Ljava/util/UUID;",
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && "net/minecraft/world/level/levelgen/feature/Feature".equals(owner)
                            && "Lnet/minecraft/world/level/levelgen/feature/Feature;".equals(fDesc)) {
                        super.visitFieldInsn(
                                Opcodes.GETSTATIC,
                                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyAbstractFeature",
                                "DEFAULT_FEATURE",
                                "Lnet/minecraft/world/level/levelgen/feature/Feature;"
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && "Lnet/minecraft/tags/TagKey;".equals(fDesc)
                            && owner != null
                            && owner.startsWith("io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge$Tags$")) {
                        super.visitLdcInsn(owner);
                        super.visitLdcInsn(fName);
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge$Tags",
                                "resolveTag",
                                "(Ljava/lang/String;Ljava/lang/String;)Lnet/minecraft/tags/TagKey;",
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETSTATIC) {
                        BridgeMappingsRegistry.DyedFieldAccess dyed = registry.resolveDyedCollectionField(owner, fName, fDesc);
                        if (dyed != null) {
                            super.visitFieldInsn(
                                    Opcodes.GETSTATIC,
                                    dyed.owner(),
                                    dyed.collectionField(),
                                    "Lnet/minecraft/world/level/block/ColorCollection;"
                            );
                            super.visitMethodInsn(
                                    Opcodes.INVOKEVIRTUAL,
                                    "net/minecraft/world/level/block/ColorCollection",
                                    dyed.accessorMethod(),
                                    "()Ljava/lang/Object;",
                                    false
                            );
                            super.visitTypeInsn(Opcodes.CHECKCAST, dyed.targetType());
                            return;
                        }
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && "net/minecraft/world/level/gameevent/GameEvent".equals(owner)
                            && "Lnet/minecraft/world/level/gameevent/GameEvent;".equals(fDesc)) {
                        super.visitLdcInsn(fName);
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge",
                                "resolveGameEventField",
                                "(Ljava/lang/String;)Lnet/minecraft/world/level/gameevent/GameEvent;",
                                false
                        );
                        return;
                    }
                    if (isLegacyRecordFieldAccess(opcode, owner, fName, fDesc)) {
                        super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, fName, "()" + fDesc, false);
                        return;
                    }
                    if ((opcode == Opcodes.GETFIELD || opcode == Opcodes.PUTFIELD)
                            && "fallDistance".equals(fName)
                            && "F".equals(fDesc)
                            && isEntityHierarchyOwner(owner, hierarchy)) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyEntityBridge",
                                opcode == Opcodes.GETFIELD ? "getFallDistance" : "setFallDistance",
                                opcode == Opcodes.GETFIELD
                                        ? "(Lnet/minecraft/world/entity/Entity;)F"
                                        : "(Lnet/minecraft/world/entity/Entity;F)V",
                                false
                        );
                        return;
                    }
                    if ((opcode == Opcodes.GETFIELD || opcode == Opcodes.PUTFIELD)
                            && "net/minecraft/client/Options".equals(owner)
                            && "hideGui".equals(fName)
                            && "Z".equals(fDesc)) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyClientShims",
                                opcode == Opcodes.GETFIELD ? "isHideGui" : "setHideGui",
                                opcode == Opcodes.GETFIELD
                                        ? "(Lnet/minecraft/client/Options;)Z"
                                        : "(Lnet/minecraft/client/Options;Z)V",
                                false
                        );
                        return;
                    }
                    if ((opcode == Opcodes.GETFIELD || opcode == Opcodes.PUTFIELD)
                            && ("ear".equals(fName) || "cloak".equals(fName))
                            && "Lnet/minecraft/client/model/geom/ModelPart;".equals(fDesc)
                            && isPlayerModelHierarchyOwner(owner, hierarchy)) {
                        String methodName = "ear".equals(fName)
                                ? (opcode == Opcodes.GETFIELD ? "getPlayerModelEar" : "setPlayerModelEar")
                                : (opcode == Opcodes.GETFIELD ? "getPlayerModelCloak" : "setPlayerModelCloak");
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyClientShims",
                                methodName,
                                opcode == Opcodes.GETFIELD
                                        ? "(Ljava/lang/Object;)Lnet/minecraft/client/model/geom/ModelPart;"
                                        : "(Ljava/lang/Object;Lnet/minecraft/client/model/geom/ModelPart;)V",
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETFIELD
                            && "net/minecraft/world/entity/player/Inventory".equals(owner)
                            && ("armor".equals(fName) || "offhand".equals(fName))
                            && "Lnet/minecraft/core/NonNullList;".equals(fDesc)) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyEntityBridge",
                                "armor".equals(fName) ? "getInventoryArmor" : "getInventoryOffhand",
                                "(Lnet/minecraft/world/entity/player/Inventory;)Lnet/minecraft/core/NonNullList;",
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETFIELD
                            && "swinging".equals(fName)
                            && "Z".equals(fDesc)
                            && isEntityHierarchyOwner(owner, hierarchy)) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyEntityBridge",
                                "isEntitySwinging",
                                "(Lnet/minecraft/world/entity/Entity;)Z",
                                false
                        );
                        return;
                    }
                    EntityFieldRedirect v57Redirect = resolveV57EntityFieldRedirect(opcode, owner, fName, fDesc, hierarchy);
                    if (v57Redirect != null) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                v57Redirect.owner(),
                                v57Redirect.methodName(),
                                v57Redirect.methodDesc(),
                                false
                        );
                        return;
                    }
                    EntityFieldRedirect entityModelRedirect = resolveEntityModelFieldRedirect(opcode, owner, fName, fDesc, hierarchy);
                    if (entityModelRedirect != null) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                entityModelRedirect.owner(),
                                entityModelRedirect.methodName(),
                                entityModelRedirect.methodDesc(),
                                false
                        );
                        return;
                    }
                    EntityFieldRedirect renderStateRedirect = resolveEntityRenderStateFieldRedirect(opcode, owner, fName, fDesc, hierarchy);
                    if (renderStateRedirect != null) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                renderStateRedirect.owner(),
                                renderStateRedirect.methodName(),
                                renderStateRedirect.methodDesc(),
                                false
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETSTATIC
                            && isRenderTypeSubclassField(owner, fName, fDesc, hierarchy)) {
                        super.visitFieldInsn(
                                Opcodes.GETSTATIC,
                                "io/github/mcbridge/shim/mc/LegacyClientShims$RenderStateShard",
                                fName,
                                fDesc
                        );
                        return;
                    }
                    if (opcode == Opcodes.GETFIELD
                            && "net/minecraft/client/renderer/RenderBuffers".equals(owner)
                            && ("fixedBuffers".equals(fName) || "f_110093_".equals(fName) || "field_20956".equals(fName))
                            && "Ljava/util/SortedMap;".equals(fDesc)) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyClientShims",
                                "getRenderBuffersFixedBuffers",
                                "(Lnet/minecraft/client/renderer/RenderBuffers;)Ljava/util/SortedMap;",
                                false
                        );
                        return;
                    }
                    if ((opcode == Opcodes.GETFIELD || opcode == Opcodes.PUTFIELD)
                            && "portalEntrancePos".equals(fName)
                            && "Lnet/minecraft/core/BlockPos;".equals(fDesc)
                            && isEntityHierarchyOwner(owner, hierarchy)) {
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "io/github/mcbridge/shim/mc/LegacyEntityBridge",
                                opcode == Opcodes.GETFIELD ? "getPortalEntrancePos" : "setPortalEntrancePos",
                                opcode == Opcodes.GETFIELD
                                        ? "(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/core/BlockPos;"
                                        : "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;)V",
                                false
                        );
                        return;
                    }
                    super.visitFieldInsn(opcode, owner, fName, fDesc);
                }

                @Override
                public void visitEnd() {
                    super.visitEnd();
                    if (hasConstructorRewrites) {
                        rewriteConstructorsToFactories(this, registry);
                    }
                    this.accept(downstream);
                }
            };
        }

        @Override
        public void visitEnd() {
            if (!isMixinClass
                    && (currentAccess & Opcodes.ACC_INTERFACE) == 0
                    && hasLegacyDefineSynchedData
                    && !hasNewDefineSynchedData
                    && isEntityHierarchyOwner(currentSuperName, hierarchy)) {
                String builderSig = "(Lnet/minecraft/network/syncher/SynchedEntityData$Builder;)V";
                MethodVisitor mv = super.visitMethod(Opcodes.ACC_PROTECTED, "defineSynchedData", builderSig, null, null);
                if (mv != null) {
                    mv.visitCode();
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitVarInsn(Opcodes.ALOAD, 1);
                    mv.visitMethodInsn(Opcodes.INVOKESPECIAL, currentSuperName, "defineSynchedData", builderSig, false);
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitVarInsn(Opcodes.ALOAD, 1);
                    mv.visitMethodInsn(
                            Opcodes.INVOKESTATIC,
                            "io/github/mcbridge/shim/mc/LegacyEntityBridge",
                            "invokeLegacyDefineSynchedData",
                            "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/syncher/SynchedEntityData$Builder;)V",
                            false
                    );
                    mv.visitInsn(Opcodes.RETURN);
                    mv.visitMaxs(2, 2);
                    mv.visitEnd();
                }
            }
            if (!isMixinClass
                    && currentClassName != null
                    && !currentClassName.startsWith("net/minecraft/")
                    && !currentClassName.startsWith("io/github/mcbridge/")
                    && (currentAccess & (Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT)) == 0
                    && implementsNeutralMob) {
                emitNeutralMobBridgeMethods();
            }
            if (hasStaticAutowiredField && !sawClinit && currentClassName != null) {
                MethodVisitor mv = super.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
                if (mv != null) {
                    mv.visitCode();
                    emitBeanContextInjectStatic(mv, currentClassName);
                    mv.visitInsn(Opcodes.RETURN);
                    mv.visitMaxs(1, 0);
                    mv.visitEnd();
                }
            }
            if (!indyBridges.isEmpty()) {
                boolean curIsIface = (currentAccess & Opcodes.ACC_INTERFACE) != 0;
                int bridgeAccess = (curIsIface ? Opcodes.ACC_PUBLIC : Opcodes.ACC_PRIVATE)
                        | Opcodes.ACC_STATIC
                        | Opcodes.ACC_SYNTHETIC;
                for (IndyBridgeSpec bridge : indyBridges) {
                    MethodVisitor mv = super.visitMethod(bridgeAccess, bridge.name(), bridge.desc(), null, null);
                    if (mv != null) {
                        mv.visitCode();
                        Type[] bridgeArgs = Type.getArgumentTypes(bridge.desc());
                        Type[] targetArgs = Type.getArgumentTypes(bridge.target().getDesc());
                        Type retType = Type.getReturnType(bridge.target().getDesc());
                        int slot = 0;
                        for (int i = 0; i < bridgeArgs.length; i++) {
                            mv.visitVarInsn(bridgeArgs[i].getOpcode(Opcodes.ILOAD), slot);
                            if (i < targetArgs.length
                                    && !bridgeArgs[i].equals(targetArgs[i])
                                    && (targetArgs[i].getSort() == Type.OBJECT || targetArgs[i].getSort() == Type.ARRAY)
                                    && !"java/lang/Object".equals(targetArgs[i].getInternalName())) {
                                mv.visitTypeInsn(Opcodes.CHECKCAST, targetArgs[i].getInternalName());
                            }
                            slot += bridgeArgs[i].getSize();
                        }
                        mv.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                bridge.target().getOwner(),
                                bridge.target().getName(),
                                bridge.target().getDesc(),
                                bridge.target().isInterface()
                        );
                        mv.visitInsn(retType.getOpcode(Opcodes.IRETURN));
                        mv.visitMaxs(Math.max(slot, retType.getSize()), slot);
                        mv.visitEnd();
                    }
                }
            }
            super.visitEnd();
        }

        private void emitNeutralMobBridgeMethods() {
            String eb = "io/github/mcbridge/shim/mc/LegacyEntityBridge";
            String nmDesc = "Lnet/minecraft/world/entity/NeutralMob;";
            if (hasLegacyGetRemainingAngerTime && !hasNewGetPersistentAngerEndTime) {
                MethodVisitor mv = super.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC, "getPersistentAngerEndTime", "()J", null, null);
                if (mv != null) {
                    mv.visitCode();
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, currentClassName, "getRemainingPersistentAngerTime", "()I", false);
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, eb, "neutralGetAngerEndTime", "(" + nmDesc + "I)J", false);
                    mv.visitInsn(Opcodes.LRETURN);
                    mv.visitMaxs(2, 1);
                    mv.visitEnd();
                }
            }
            if (hasLegacySetRemainingAngerTime && !hasNewSetPersistentAngerEndTime) {
                MethodVisitor mv = super.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC, "setPersistentAngerEndTime", "(J)V", null, null);
                if (mv != null) {
                    mv.visitCode();
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitVarInsn(Opcodes.LLOAD, 1);
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, eb, "neutralToRemainingTicks", "(" + nmDesc + "J)I", false);
                    mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, currentClassName, "setRemainingPersistentAngerTime", "(I)V", false);
                    mv.visitInsn(Opcodes.RETURN);
                    mv.visitMaxs(4, 3);
                    mv.visitEnd();
                }
            }
            if (hasLegacyGetAngerTargetUuid && !hasNewGetAngerTargetRef) {
                MethodVisitor mv = super.visitMethod(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC,
                        "getPersistentAngerTarget",
                        "()Lnet/minecraft/world/entity/EntityReference;",
                        null,
                        null
                );
                if (mv != null) {
                    mv.visitCode();
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, currentClassName, "getPersistentAngerTarget", "()Ljava/util/UUID;", false);
                    mv.visitMethodInsn(
                            Opcodes.INVOKESTATIC,
                            eb,
                            "uuidToEntityReference",
                            "(Ljava/util/UUID;)Lnet/minecraft/world/entity/EntityReference;",
                            false
                    );
                    mv.visitInsn(Opcodes.ARETURN);
                    mv.visitMaxs(1, 1);
                    mv.visitEnd();
                }
            }
            if (hasLegacySetAngerTargetUuid && !hasNewSetAngerTargetRef) {
                MethodVisitor mv = super.visitMethod(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC,
                        "setPersistentAngerTarget",
                        "(Lnet/minecraft/world/entity/EntityReference;)V",
                        null,
                        null
                );
                if (mv != null) {
                    mv.visitCode();
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitVarInsn(Opcodes.ALOAD, 1);
                    mv.visitMethodInsn(
                            Opcodes.INVOKESTATIC,
                            eb,
                            "entityReferenceToUuid",
                            "(Lnet/minecraft/world/entity/EntityReference;)Ljava/util/UUID;",
                            false
                    );
                    mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, currentClassName, "setPersistentAngerTarget", "(Ljava/util/UUID;)V", false);
                    mv.visitInsn(Opcodes.RETURN);
                    mv.visitMaxs(2, 2);
                    mv.visitEnd();
                }
            }
        }

        private static void emitBeanContextInjectStatic(MethodVisitor mv, String internalClassName) {
            mv.visitLdcInsn(Type.getObjectType(internalClassName));
            mv.visitMethodInsn(
                    Opcodes.INVOKESTATIC,
                    "io/github/mcbridge/shim/external/LegacyExternalLibsBridge$BeanContext",
                    "injectStatic",
                    "(Ljava/lang/Class;)V",
                    false
            );
        }

        private static void rewriteConstructorsToFactories(MethodNode mn, BridgeMappingsRegistry registry) {
            AbstractInsnNode[] insns = mn.instructions.toArray();
            for (int i = 0; i < insns.length; i++) {
                if (!(insns[i] instanceof MethodInsnNode initCall)
                        || initCall.getOpcode() != Opcodes.INVOKESPECIAL
                        || !"<init>".equals(initCall.name)) {
                    continue;
                }
                BridgeMappingsRegistry.MethodRedirect factory = registry.resolveConstructorFactory(initCall.owner, initCall.desc);
                if (factory == null) {
                    continue;
                }
                int depth = 0;
                TypeInsnNode matchingNew = null;
                for (int j = i - 1; j >= 0; j--) {
                    AbstractInsnNode prev = insns[j];
                    if (prev instanceof MethodInsnNode m
                            && m.getOpcode() == Opcodes.INVOKESPECIAL
                            && "<init>".equals(m.name)
                            && initCall.owner.equals(m.owner)) {
                        depth++;
                    } else if (prev instanceof TypeInsnNode t
                            && t.getOpcode() == Opcodes.NEW
                            && initCall.owner.equals(t.desc)) {
                        if (depth > 0) {
                            depth--;
                        } else {
                            matchingNew = t;
                            break;
                        }
                    }
                }
                if (matchingNew == null) {
                    continue;
                }
                AbstractInsnNode afterNew = nextRealInstruction(matchingNew.getNext());
                if (afterNew != null && afterNew.getOpcode() == Opcodes.DUP) {
                    mn.instructions.remove(matchingNew);
                    mn.instructions.remove(afterNew);
                    mn.instructions.set(initCall, new MethodInsnNode(
                            Opcodes.INVOKESTATIC, factory.owner(), factory.name(), factory.desc(), factory.isInterface()
                    ));
                } else if (afterNew != null
                        && afterNew.getOpcode() != Opcodes.DUP_X1
                        && afterNew.getOpcode() != Opcodes.DUP_X2
                        && afterNew.getOpcode() != Opcodes.DUP2
                        && afterNew.getOpcode() != Opcodes.SWAP) {
                    mn.instructions.remove(matchingNew);
                    MethodInsnNode call = new MethodInsnNode(
                            Opcodes.INVOKESTATIC, factory.owner(), factory.name(), factory.desc(), factory.isInterface()
                    );
                    mn.instructions.insertBefore(initCall, call);
                    mn.instructions.set(initCall, new InsnNode(Opcodes.POP));
                }
            }
        }

        private static AbstractInsnNode nextRealInstruction(AbstractInsnNode node) {
            AbstractInsnNode cur = node;
            while (cur != null && (cur.getType() == AbstractInsnNode.LINE || cur.getType() == AbstractInsnNode.FRAME)) {
                cur = cur.getNext();
            }
            return cur;
        }

        private static AnnotationVisitor wrapMixinAnnotation(
                AnnotationVisitor delegate,
                String desc,
                BridgeMappingsRegistry registry,
                java.util.List<String> mixinTargets
        ) {
            if (delegate == null || desc == null || (!desc.startsWith("Lorg/spongepowered/asm/mixin/") && !desc.startsWith("Lcom/llamalad7/mixinextras/"))) {
                return delegate;
            }
            boolean isInvoker = "Lorg/spongepowered/asm/mixin/gen/Invoker;".equals(desc);
            return new RemappingAnnotationVisitor(delegate, registry, mixinTargets, false, isInvoker);
        }

        private static AnnotationVisitor collectMixinTargetsVisitor(
                AnnotationVisitor delegate,
                java.util.List<String> outTargets,
                BridgeMappingsRegistry registry
        ) {
            return new AnnotationVisitor(Opcodes.ASM9, delegate) {
                @Override
                public void visit(String name, Object value) {
                    if (value instanceof Type t && t.getSort() == Type.OBJECT) {
                        addUnique(outTargets, registry.resolveClass(t.getInternalName()));
                    } else if (value instanceof String s && ("targets".equals(name) || "value".equals(name) || name == null)) {
                        String internal = s.replace('.', '/');
                        addUnique(outTargets, registry.resolveClass(internal));
                    }
                    super.visit(name, value);
                }

                @Override
                public AnnotationVisitor visitArray(String name) {
                    AnnotationVisitor arr = super.visitArray(name);
                    if ("value".equals(name) || "targets".equals(name)) {
                        return collectMixinTargetsVisitor(arr, outTargets, registry);
                    }
                    return arr;
                }

                private static void addUnique(java.util.List<String> list, String item) {
                    if (item != null && !item.isEmpty() && !list.contains(item)) {
                        list.add(item);
                    }
                }
            };
        }
    }

    private static final class RemappingAnnotationVisitor extends AnnotationVisitor {
        private final BridgeMappingsRegistry registry;
        private final java.util.List<String> mixinTargets;
        private final boolean inMethodArray;
        private final boolean isInvokerAnnotation;

        RemappingAnnotationVisitor(
                AnnotationVisitor next,
                BridgeMappingsRegistry registry,
                java.util.List<String> mixinTargets,
                boolean inMethodArray,
                boolean isInvokerAnnotation
        ) {
            super(Opcodes.ASM9, next);
            this.registry = registry;
            this.mixinTargets = mixinTargets;
            this.inMethodArray = inMethodArray;
            this.isInvokerAnnotation = isInvokerAnnotation;
        }

        @Override
        public void visit(String name, Object value) {
            if (value instanceof String s) {
                if (inMethodArray || "method".equals(name) || (isInvokerAnnotation && "value".equals(name))) {
                    String methodMapped = registry.resolveMixinMethodTarget(mixinTargets, s);
                    if (!s.equals(methodMapped)) {
                        super.visit(name, methodMapped);
                        return;
                    }
                }
                if (shouldRemapAttr(name, s)) {
                    super.visit(name, MixinAndWidenerRewriter.remapTargetString(s, registry));
                    return;
                }
            }
            super.visit(name, value);
        }

        @Override
        public AnnotationVisitor visitAnnotation(String name, String descriptor) {
            AnnotationVisitor child = super.visitAnnotation(name, descriptor);
            boolean childInvoker = "Lorg/spongepowered/asm/mixin/gen/Invoker;".equals(descriptor);
            return child != null ? new RemappingAnnotationVisitor(child, registry, mixinTargets, false, childInvoker) : null;
        }

        @Override
        public AnnotationVisitor visitArray(String name) {
            AnnotationVisitor arr = super.visitArray(name);
            return arr != null ? new RemappingAnnotationVisitor(arr, registry, mixinTargets, "method".equals(name), false) : null;
        }

        private static boolean shouldRemapAttr(String attrName, String value) {
            if (value == null || value.isEmpty()) {
                return false;
            }
            return ("targets".equals(attrName) || "target".equals(attrName) || "method".equals(attrName) || "value".equals(attrName) || attrName == null)
                    && (value.startsWith("L") || value.contains("/") || value.startsWith("com.mojang.blaze3d.") || value.startsWith("net.fabricmc.fabric.api.client.rendering.v1.WorldRender"));
        }
    }

    private static boolean isStrippedAccessorCast(String internalName) {
        return "de/teamlapen/vampirism/mixin/accessor/TileEntityTypeAccessor".equals(internalName)
                || "de/teamlapen/vampirism/mixin/accessor/MultiNoiseBiomeSourceParameterListPresetAccessor".equals(internalName)
                || "io/github/mcbridge/shim/vampirism/LegacyVampirismBridge$TileEntityTypeAccessor".equals(internalName)
                || "io/github/mcbridge/shim/vampirism/LegacyVampirismBridge$MultiNoiseBiomeSourceParameterListPresetAccessor".equals(internalName)
                || "com/bobmowzie/mowziesmobs/server/config/ConfigurableArmorMaterial".equals(internalName)
                || "net/miauczel/legendary_monsters/mixin/StructureProcessorAccessor".equals(internalName)
                || "net/miauczel/legendary_monsters/mixin/CameraInvoker".equals(internalName)
                || "de/teamlapen/werewolves/mixin/MobEffectInstanceAccessor".equals(internalName)
                || "de/teamlapen/werewolves/mixin/TargetingConditionsAccessor".equals(internalName);
    }

    private static AnnotationVisitor scanMixinAnnotation(AnnotationVisitor delegate, boolean[] hit, BridgeMappingsRegistry registry) {
        return new AnnotationVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visit(String name, Object value) {
                if (value instanceof String s && s.contains("L") && s.contains("/") && s.contains(";")) {
                    if (!s.equals(MixinAndWidenerRewriter.remapTargetString(s, registry))) {
                        hit[0] = true;
                    }
                }
                super.visit(name, value);
            }

            @Override
            public AnnotationVisitor visitAnnotation(String name, String descriptor) {
                return scanMixinAnnotation(super.visitAnnotation(name, descriptor), hit, registry);
            }

            @Override
            public AnnotationVisitor visitArray(String name) {
                return scanMixinAnnotation(super.visitArray(name), hit, registry);
            }
        };
    }

    private static boolean isJavaObjectMethod(String name, String desc) {
        return ("equals".equals(name) && "(Ljava/lang/Object;)Z".equals(desc))
                || ("hashCode".equals(name) && "()I".equals(desc))
                || ("toString".equals(name) && "()Ljava/lang/String;".equals(desc))
                || ("getClass".equals(name) && "()Ljava/lang/Class;".equals(desc))
                || ("notify".equals(name) && "()V".equals(desc))
                || ("notifyAll".equals(name) && "()V".equals(desc))
                || ("wait".equals(name) && ("()V".equals(desc) || "(J)V".equals(desc) || "(JI)V".equals(desc)));
    }

    private static boolean hasInterfaceInvocationMismatch(
            int opcode,
            String owner,
            String mName,
            String mDesc,
            boolean isInterface,
            ClassHierarchyIndex hierarchy
    ) {
        if (hierarchy == null || owner == null) {
            return false;
        }
        if (opcode != Opcodes.INVOKEINTERFACE && opcode != Opcodes.INVOKEVIRTUAL && opcode != Opcodes.INVOKESTATIC) {
            return false;
        }
        Boolean ownerIsIface = hierarchy.isInterfaceOrNull(owner);
        if (ownerIsIface == null) {
            return false;
        }
        if (opcode == Opcodes.INVOKEINTERFACE && !ownerIsIface) {
            return true;
        }
        if (opcode == Opcodes.INVOKEVIRTUAL && ownerIsIface && !isJavaObjectMethod(mName, mDesc)) {
            return true;
        }
        return opcode == Opcodes.INVOKESTATIC && isInterface != ownerIsIface;
    }

    private static org.objectweb.asm.Handle remapMethodRedirectHandle(
            org.objectweb.asm.Handle h,
            BridgeMappingsRegistry registry,
            ClassHierarchyIndex hierarchy
    ) {
        if (h == null || h.getTag() < Opcodes.H_INVOKEVIRTUAL) {
            return h;
        }
        int op = switch (h.getTag()) {
            case Opcodes.H_INVOKEINTERFACE -> Opcodes.INVOKEINTERFACE;
            case Opcodes.H_INVOKESTATIC -> Opcodes.INVOKESTATIC;
            case Opcodes.H_INVOKESPECIAL -> Opcodes.INVOKESPECIAL;
            default -> Opcodes.INVOKEVIRTUAL;
        };
        BridgeMappingsRegistry.MethodRedirect redir = registry.resolveMethodRedirect(h.getOwner(), h.getName(), h.getDesc(), op, hierarchy);
        if (redir != null) {
            int tag = switch (redir.opcode()) {
                case Opcodes.INVOKESTATIC -> Opcodes.H_INVOKESTATIC;
                case Opcodes.INVOKEINTERFACE -> Opcodes.H_INVOKEINTERFACE;
                case Opcodes.INVOKESPECIAL -> Opcodes.H_INVOKESPECIAL;
                default -> Opcodes.H_INVOKEVIRTUAL;
            };
            return new org.objectweb.asm.Handle(tag, redir.owner(), redir.name(), redir.desc(), redir.isInterface());
        }
        Boolean ownerIsIface = hierarchy != null ? hierarchy.isInterfaceOrNull(h.getOwner()) : null;
        if (ownerIsIface != null) {
            int tag = h.getTag();
            if (tag == Opcodes.H_INVOKEINTERFACE && !ownerIsIface) {
                return new org.objectweb.asm.Handle(Opcodes.H_INVOKEVIRTUAL, h.getOwner(), h.getName(), h.getDesc(), false);
            }
            if (tag == Opcodes.H_INVOKEVIRTUAL && ownerIsIface && !isJavaObjectMethod(h.getName(), h.getDesc())) {
                return new org.objectweb.asm.Handle(Opcodes.H_INVOKEINTERFACE, h.getOwner(), h.getName(), h.getDesc(), true);
            }
            if (tag == Opcodes.H_INVOKESTATIC && h.isInterface() != ownerIsIface) {
                return new org.objectweb.asm.Handle(Opcodes.H_INVOKESTATIC, h.getOwner(), h.getName(), h.getDesc(), ownerIsIface);
            }
        }
        return h;
    }

    private static boolean indyHandleNeedsTransform(
            org.objectweb.asm.Handle h,
            BridgeMappingsRegistry registry,
            ClassHierarchyIndex hierarchy
    ) {
        if (h == null) {
            return false;
        }
        String owner = h.getOwner();
        String name = h.getName();
        String desc = h.getDesc();
        if (owner != null && !owner.equals(registry.resolveClass(owner))) {
            return true;
        }
        if (desc != null && !desc.equals(MixinAndWidenerRewriter.remapDescriptor(desc, registry))) {
            return true;
        }
        if (h.getTag() >= org.objectweb.asm.Opcodes.H_INVOKEVIRTUAL) {
            String tinyName = registry.resolveTinyMethodName(owner, name, desc);
            String resolvedOwner = registry.resolveClass(owner);
            String mappedDesc = desc != null ? MixinAndWidenerRewriter.remapDescriptor(desc, registry) : null;
            int op = switch (h.getTag()) {
                case Opcodes.H_INVOKEINTERFACE -> Opcodes.INVOKEINTERFACE;
                case Opcodes.H_INVOKESTATIC -> Opcodes.INVOKESTATIC;
                case Opcodes.H_INVOKESPECIAL -> Opcodes.INVOKESPECIAL;
                default -> Opcodes.INVOKEVIRTUAL;
            };
            if (!name.equals(tinyName)
                    || registry.resolveMethodRedirect(owner, name, desc, op, hierarchy) != null
                    || registry.resolveMethodRedirect(resolvedOwner, tinyName, mappedDesc, op, hierarchy) != null) {
                return true;
            }
            if (hasInterfaceInvocationMismatch(op, resolvedOwner, tinyName, mappedDesc, h.isInterface(), hierarchy)) {
                return true;
            }
        } else {
            String tinyField = registry.resolveTinyField(owner, name, desc);
            if (!name.equals(tinyField) || registry.resolveFieldRedirect(owner, name, desc, hierarchy) != null) {
                return true;
            }
        }
        return false;
    }

    private static final class SetOfAnnotations {
        boolean matches(String desc) {
            return "Lnet/neoforged/fml/common/Mod;".equals(desc)
                    || "Lnet/minecraftforge/fml/common/Mod;".equals(desc);
        }
    }
}
