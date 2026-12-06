package io.github.mcbridge.loader;

import io.github.mcbridge.metadata.MiniJson;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runtime Mixin compatibility guard attached to bridged mod Mixin configurations.
 *
 * <p>Validates target existence, {@code @Shadow} fields/methods, {@code @Accessor}/{@code @Invoker}
 * bindings, {@code @Overwrite} signatures, and injector method targets via bytecode inspection
 * (without initializing {@code net.minecraft.*} classes) so legacy Mixins targeting removed or
 * signature-changed MC 26.3 members degrade cleanly instead of crashing startup.
 */
public final class BridgeMixinGuardPlugin implements IMixinConfigPlugin {

    public static final String META_RESOURCE = "META-INF/mcbridge-mixin-meta.json";

    private static final Set<String> INJECTOR_ANNOTATIONS = Set.of(
            "Lorg/spongepowered/asm/mixin/injection/Inject;",
            "Lorg/spongepowered/asm/mixin/injection/Redirect;",
            "Lorg/spongepowered/asm/mixin/injection/ModifyArg;",
            "Lorg/spongepowered/asm/mixin/injection/ModifyArgs;",
            "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;",
            "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;",
            "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;",
            "Lcom/llamalad7/mixinextras/injector/ModifyReceiver;",
            "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;",
            "Lcom/llamalad7/mixinextras/injector/WrapWithCondition;",
            "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;",
            "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;"
    );

    private static final Map<String, MetaEntry> META_CACHE = new ConcurrentHashMap<>(loadAllMetadata());
    private static final Map<String, Map<String, Map<String, String>>> REFMAP_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> LOGGED_SKIPS = ConcurrentHashMap.newKeySet();

    private IMixinConfigPlugin delegate;
    private String refmapPath;
    private Boolean mcClasspathReadable;

    private record MetaEntry(String delegatePlugin, String refmapPath) {}

    @Override
    public void onLoad(String mixinPackage) {
        MetaEntry meta = resolveMeta(mixinPackage);
        if (meta != null) {
            this.refmapPath = meta.refmapPath();
            if (meta.delegatePlugin() != null && !meta.delegatePlugin().isBlank()) {
                try {
                    Class<?> cls = Class.forName(meta.delegatePlugin(), true, BridgeMixinGuardPlugin.class.getClassLoader());
                    if (cls.getDeclaredConstructor().newInstance() instanceof IMixinConfigPlugin plugin) {
                        this.delegate = plugin;
                        this.delegate.onLoad(mixinPackage);
                    }
                } catch (Throwable t) {
                    System.err.println("[ErlikBridger/MixinGuard] Delegate plugin init failed (" + meta.delegatePlugin() + "): " + t.getMessage());
                }
            }
        }
    }

    @Override
    public String getRefMapperConfig() {
        if (delegate != null) {
            try {
                return delegate.getRefMapperConfig();
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (delegate != null) {
            try {
                if (!delegate.shouldApplyMixin(targetClassName, mixinClassName)) {
                    return false;
                }
            } catch (Throwable t) {
                logSkip(mixinClassName, "delegate plugin rejected: " + t.getMessage());
                return false;
            }
        }

        return evaluateCompatibility(targetClassName, mixinClassName, refmapPath);
    }

    /**
     * Package/test-visible validation entrypoint that checks bytecode compatibility between
     * {@code mixinClassName} and {@code targetClassName} without loading target JVM classes.
     */
    public boolean evaluateCompatibility(String targetClassName, String mixinClassName, String activeRefmapPath) {
        if ("de.teamlapen.vampirism.misc.mixin.client.SplashManagerMixin".equals(mixinClassName)) {
            logSkip(mixinClassName, "mutates immutable SplashManager.prepare list in MC 26.3");
            return false;
        }
        if ("software.bernie.geckolib.mixin.client.TextureManagerMixin".equals(mixinClassName)) {
            logSkip(mixinClassName, "incompatible with MC 26.3 TextureManager.registerAndLoad");
            return false;
        }

        ClassNode targetNode = loadClassNode(targetClassName);
        if (targetNode == null) {
            if (!isMinecraftTarget(targetClassName) || isMinecraftClasspathReadable()) {
                logSkip(mixinClassName, "target class missing: " + targetClassName);
                return false;
            }
            return true;
        }

        ClassNode mixinNode = loadClassNode(mixinClassName);
        if (mixinNode == null) {
            return true;
        }

        Map<String, String> refmap = loadMixinRefmap(activeRefmapPath, mixinClassName.replace('.', '/'));
        List<ClassNode> hierarchy = collectHierarchy(targetNode);

        String failure = validateShadowsAndMembers(mixinNode, targetNode, hierarchy, refmap);
        if (failure != null) {
            logSkip(mixinClassName, failure);
            return false;
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
        if (delegate != null) {
            try {
                delegate.acceptTargets(myTargets, otherTargets);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public List<String> getMixins() {
        if (delegate != null) {
            try {
                return delegate.getMixins();
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (delegate != null) {
            try {
                delegate.preApply(targetClassName, targetClass, mixinClassName, mixinInfo);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (delegate != null) {
            try {
                delegate.postApply(targetClassName, targetClass, mixinClassName, mixinInfo);
            } catch (Throwable ignored) {
            }
        }
    }

    private String validateShadowsAndMembers(
            ClassNode mixinNode,
            ClassNode targetNode,
            List<ClassNode> hierarchy,
            Map<String, String> refmap
    ) {
        if (mixinNode.fields != null) {
            for (FieldNode fn : mixinNode.fields) {
                List<AnnotationNode> anns = allAnnotations(fn.visibleAnnotations, fn.invisibleAnnotations);
                AnnotationNode shadowAnn = findAnnotation(anns, "Lorg/spongepowered/asm/mixin/Shadow;");
                if (shadowAnn != null) {
                    if (!hasFieldInHierarchy(hierarchy, fn.name, fn.desc, getAliases(shadowAnn), refmap)) {
                        return "@Shadow field missing on " + targetNode.name + ": " + fn.name + " " + fn.desc;
                    }
                }
            }
        }

        if (mixinNode.methods != null) {
            for (MethodNode mn : mixinNode.methods) {
                List<AnnotationNode> anns = allAnnotations(mn.visibleAnnotations, mn.invisibleAnnotations);
                AnnotationNode shadowAnn = findAnnotation(anns, "Lorg/spongepowered/asm/mixin/Shadow;");
                if (shadowAnn != null && !"<init>".equals(mn.name) && !"<clinit>".equals(mn.name)) {
                    if (!hasMethodInHierarchy(hierarchy, mn.name, mn.desc, getAliases(shadowAnn), refmap)) {
                        return "@Shadow method missing on " + targetNode.name + ": " + mn.name + mn.desc;
                    }
                }

                AnnotationNode overwriteAnn = findAnnotation(anns, "Lorg/spongepowered/asm/mixin/Overwrite;");
                if (overwriteAnn != null) {
                    if (!hasMethodInHierarchy(hierarchy, mn.name, mn.desc, getAliases(overwriteAnn), refmap)) {
                        return "@Overwrite method missing on " + targetNode.name + ": " + mn.name + mn.desc;
                    }
                }

                AnnotationNode accessorAnn = findAnnotation(anns, "Lorg/spongepowered/asm/mixin/gen/Accessor;");
                if (accessorAnn != null) {
                    String fieldTarget = deriveAccessorField(mn, accessorAnn, refmap);
                    if (fieldTarget != null && !hasFieldForAccessor(hierarchy, fieldTarget, mn.desc, refmap)) {
                        return "@Accessor field missing or mismatched on " + targetNode.name + ": " + fieldTarget + " " + mn.desc;
                    }
                }

                AnnotationNode invokerAnn = findAnnotation(anns, "Lorg/spongepowered/asm/mixin/gen/Invoker;");
                if (invokerAnn != null) {
                    String methodTarget = deriveInvokerMethod(mn, invokerAnn, refmap);
                    if (methodTarget != null && !hasInvokerTargetInHierarchy(hierarchy, methodTarget, mn.desc, refmap)) {
                        return "@Invoker method missing on " + targetNode.name + ": " + methodTarget + mn.desc;
                    }
                }

                for (AnnotationNode ann : anns) {
                    if (!INJECTOR_ANNOTATIONS.contains(ann.desc)) {
                        continue;
                    }
                    if (!isInjectorRequired(ann)) {
                        continue;
                    }
                    List<String> methodSpecs = getStringOrArrayAttr(ann, "method");
                    if (methodSpecs.isEmpty()) {
                        continue;
                    }
                    Type[] requiredInjectPrefix = "Lorg/spongepowered/asm/mixin/injection/Inject;".equals(ann.desc)
                            ? extractInjectCallbackPrefix(mn)
                            : null;
                    boolean matchedAny = false;
                    for (String rawSpec : methodSpecs) {
                        String spec = resolveRefmapSpec(rawSpec, refmap);
                        if (matchesDeclaredTargetMethod(targetNode, hierarchy, spec, requiredInjectPrefix)) {
                            matchedAny = true;
                            break;
                        }
                    }
                    if (!matchedAny) {
                        return "injector target missing on " + targetNode.name + ": " + mn.name + " -> " + methodSpecs;
                    }
                }
            }
        }
        return null;
    }

    private static Type[] extractInjectCallbackPrefix(MethodNode handler) {
        if (hasSpecialParamAnnotations(handler)) {
            return null;
        }
        Type[] args = Type.getArgumentTypes(handler.desc);
        for (int i = 0; i < args.length; i++) {
            String desc = args[i].getDescriptor();
            if ("Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;".equals(desc)
                    || "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;".equals(desc)) {
                return i == 0 ? new Type[0] : java.util.Arrays.copyOf(args, i);
            }
        }
        return null;
    }

    private static boolean hasSpecialParamAnnotations(MethodNode handler) {
        return hasAnyParamAnn(handler.visibleParameterAnnotations)
                || hasAnyParamAnn(handler.invisibleParameterAnnotations);
    }

    private static boolean hasAnyParamAnn(List<AnnotationNode>[] paramAnns) {
        if (paramAnns == null) {
            return false;
        }
        for (List<AnnotationNode> list : paramAnns) {
            if (list != null && !list.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesDeclaredTargetMethod(
            ClassNode targetNode,
            List<ClassNode> hierarchy,
            String rawSpec,
            Type[] requiredInjectPrefix
    ) {
        if (rawSpec == null || rawSpec.isBlank()) {
            return false;
        }
        String spec = rawSpec.trim();
        if (spec.startsWith("L") && spec.contains(";")) {
            int semi = spec.indexOf(';');
            spec = spec.substring(semi + 1);
        }
        if ("<init>".equals(spec) || "<clinit>".equals(spec)) {
            return matchesMethodList(targetNode.methods, spec, null, requiredInjectPrefix);
        }
        int paren = spec.indexOf('(');
        if (paren >= 0) {
            String name = spec.substring(0, paren);
            String desc = spec.substring(paren);
            return matchesMethodList(targetNode.methods, name, desc, requiredInjectPrefix)
                    || matchesMethodInHierarchy(hierarchy, name, desc, requiredInjectPrefix);
        }
        return matchesMethodList(targetNode.methods, spec, null, requiredInjectPrefix);
    }

    private static boolean matchesMethodInHierarchy(
            List<ClassNode> hierarchy,
            String name,
            String desc,
            Type[] requiredInjectPrefix
    ) {
        for (ClassNode cn : hierarchy) {
            if (matchesMethodList(cn.methods, name, desc, requiredInjectPrefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesMethodList(
            List<MethodNode> methods,
            String nameSpec,
            String descSpec,
            Type[] requiredInjectPrefix
    ) {
        if (methods == null) {
            return false;
        }
        boolean isWildcard = nameSpec.contains("*") || nameSpec.startsWith("^");
        for (MethodNode mn : methods) {
            boolean nameOk;
            if (isWildcard) {
                try {
                    String regex = nameSpec.startsWith("^") ? nameSpec : nameSpec.replace("*", ".*");
                    nameOk = mn.name.matches(regex);
                } catch (RuntimeException ignored) {
                    nameOk = false;
                }
            } else {
                nameOk = nameSpec.equals(mn.name);
            }
            if (!nameOk) {
                continue;
            }
            if (descSpec != null && !descSpec.equals(mn.desc)) {
                continue;
            }
            if (requiredInjectPrefix != null && requiredInjectPrefix.length > 0) {
                Type[] targetArgs = Type.getArgumentTypes(mn.desc);
                if (targetArgs.length < requiredInjectPrefix.length) {
                    continue;
                }
                boolean argsOk = true;
                for (int i = 0; i < requiredInjectPrefix.length; i++) {
                    if (!requiredInjectPrefix[i].equals(targetArgs[i])) {
                        argsOk = false;
                        break;
                    }
                }
                if (!argsOk) {
                    continue;
                }
            }
            return true;
        }
        return false;
    }

    private static boolean hasFieldInHierarchy(
            List<ClassNode> hierarchy,
            String fieldName,
            String fieldDesc,
            List<String> aliases,
            Map<String, String> refmap
    ) {
        List<String> candidates = expandCandidates(fieldName, aliases, refmap);
        for (ClassNode cn : hierarchy) {
            if (cn.fields == null) {
                continue;
            }
            for (FieldNode fn : cn.fields) {
                if (candidates.contains(fn.name) && (fieldDesc == null || fieldDesc.equals(fn.desc))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasFieldForAccessor(
            List<ClassNode> hierarchy,
            String fieldName,
            String accessorMethodDesc,
            Map<String, String> refmap
    ) {
        String expectedFieldDesc = null;
        if (accessorMethodDesc != null && accessorMethodDesc.startsWith("(")) {
            Type[] args = Type.getArgumentTypes(accessorMethodDesc);
            Type ret = Type.getReturnType(accessorMethodDesc);
            if (args.length == 0 && ret.getSort() != Type.VOID) {
                expectedFieldDesc = ret.getDescriptor();
            } else if (args.length == 1 && ret.getSort() == Type.VOID) {
                expectedFieldDesc = args[0].getDescriptor();
            }
        }
        List<String> candidates = expandCandidates(fieldName, List.of(), refmap);
        for (ClassNode cn : hierarchy) {
            if (cn.fields == null) {
                continue;
            }
            for (FieldNode fn : cn.fields) {
                if (!candidates.contains(fn.name) && !candidates.contains(fn.name.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                if (expectedFieldDesc != null
                        && !"Ljava/lang/Object;".equals(expectedFieldDesc)
                        && !expectedFieldDesc.equals(fn.desc)) {
                    return false;
                }
                return true;
            }
        }
        return false;
    }

    private static boolean hasMethodInHierarchy(
            List<ClassNode> hierarchy,
            String methodName,
            String methodDesc,
            List<String> aliases,
            Map<String, String> refmap
    ) {
        List<String> candidates = expandCandidates(methodName, aliases, refmap);
        for (ClassNode cn : hierarchy) {
            if (cn.methods == null) {
                continue;
            }
            for (MethodNode mn : cn.methods) {
                for (String cand : candidates) {
                    String candName = cand;
                    String candDesc = methodDesc;
                    int paren = cand.indexOf('(');
                    if (paren >= 0) {
                        candName = cand.substring(0, paren);
                        candDesc = cand.substring(paren);
                    }
                    if (candName.equals(mn.name) && (candDesc == null || candDesc.equals(mn.desc))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean hasInvokerTargetInHierarchy(
            List<ClassNode> hierarchy,
            String targetSpec,
            String invokerDesc,
            Map<String, String> refmap
    ) {
        String resolved = resolveRefmapSpec(targetSpec, refmap);
        String name = resolved;
        String desc = null;
        if (name.startsWith("L") && name.contains(";")) {
            name = name.substring(name.indexOf(';') + 1);
        }
        int paren = name.indexOf('(');
        if (paren >= 0) {
            desc = name.substring(paren);
            name = name.substring(0, paren);
        }
        Type[] expectedArgTypes = invokerDesc != null && invokerDesc.startsWith("(")
                ? Type.getArgumentTypes(invokerDesc)
                : null;
        String expectedRet = invokerDesc != null && invokerDesc.startsWith("(")
                ? Type.getReturnType(invokerDesc).getDescriptor()
                : null;
        for (ClassNode cn : hierarchy) {
            if (cn.methods == null) {
                continue;
            }
            for (MethodNode mn : cn.methods) {
                if (!name.equals(mn.name)) {
                    continue;
                }
                if (desc != null) {
                    if (desc.equals(mn.desc)) {
                        return true;
                    }
                } else if (expectedArgTypes == null || invokerArgsMatch(expectedArgTypes, Type.getArgumentTypes(mn.desc))) {
                    if (!"<init>".equals(name)
                            && expectedRet != null
                            && !"Ljava/lang/Object;".equals(expectedRet)) {
                        String actualRet = Type.getReturnType(mn.desc).getDescriptor();
                        if (!expectedRet.equals(actualRet)) {
                            continue;
                        }
                    }
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean invokerArgsMatch(Type[] expected, Type[] actual) {
        if (expected.length != actual.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            String e = expected[i].getDescriptor();
            String a = actual[i].getDescriptor();
            if (!e.equals(a) && !"Ljava/lang/Object;".equals(e) && !"Ljava/lang/Object;".equals(a)) {
                return false;
            }
        }
        return true;
    }

    private static List<String> expandCandidates(String base, List<String> aliases, Map<String, String> refmap) {
        List<String> out = new ArrayList<>();
        addRefmapCandidate(out, base, refmap);
        if (aliases != null) {
            for (String a : aliases) {
                addRefmapCandidate(out, a, refmap);
            }
        }
        return out;
    }

    private static void addRefmapCandidate(List<String> out, String raw, Map<String, String> refmap) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        if (!out.contains(raw)) {
            out.add(raw);
        }
        String resolved = resolveRefmapSpec(raw, refmap);
        if (resolved.startsWith("L") && resolved.contains(";")) {
            resolved = resolved.substring(resolved.indexOf(';') + 1);
        }
        int colon = resolved.indexOf(':');
        if (colon >= 0) {
            resolved = resolved.substring(0, colon);
        }
        if (!out.contains(resolved)) {
            out.add(resolved);
        }
    }

    private static String resolveRefmapSpec(String rawSpec, Map<String, String> refmap) {
        if (rawSpec == null || refmap == null || refmap.isEmpty()) {
            return rawSpec;
        }
        String mapped = refmap.get(rawSpec);
        return mapped != null && !mapped.isBlank() ? mapped : rawSpec;
    }

    private static String deriveAccessorField(MethodNode mn, AnnotationNode ann, Map<String, String> refmap) {
        String val = getStringAttr(ann, "value");
        if (val == null || val.isBlank()) {
            String n = mn.name;
            if (n.startsWith("get") && n.length() > 3) {
                val = decapitalize(n.substring(3));
            } else if (n.startsWith("set") && n.length() > 3) {
                val = decapitalize(n.substring(3));
            } else if (n.startsWith("is") && n.length() > 2) {
                val = decapitalize(n.substring(2));
            }
        }
        if (val == null) {
            return null;
        }
        String resolved = resolveRefmapSpec(val, refmap);
        int colon = resolved.indexOf(':');
        if (colon >= 0) {
            resolved = resolved.substring(0, colon);
        }
        return resolved;
    }

    private static String deriveInvokerMethod(MethodNode mn, AnnotationNode ann, Map<String, String> refmap) {
        String val = getStringAttr(ann, "value");
        if (val == null || val.isBlank()) {
            String n = mn.name;
            if (n.startsWith("call") && n.length() > 4) {
                val = decapitalize(n.substring(4));
            } else if (n.startsWith("invoke") && n.length() > 6) {
                val = decapitalize(n.substring(6));
            } else if ("<init>".equals(n)) {
                return "<init>";
            }
        }
        return val;
    }

    private static String decapitalize(String s) {
        if (s == null || s.isEmpty()) {
            return s;
        }
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    private static boolean isInjectorRequired(AnnotationNode ann) {
        if (ann.values != null) {
            for (int i = 0; i + 1 < ann.values.size(); i += 2) {
                if ("require".equals(ann.values.get(i)) && ann.values.get(i + 1) instanceof Number n) {
                    return n.intValue() > 0;
                }
            }
        }
        // Validate even when require isn't hardcoded so broken target descriptors never linger in Mixin state.
        return true;
    }

    private List<ClassNode> collectHierarchy(ClassNode root) {
        List<ClassNode> result = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        ArrayDeque<ClassNode> queue = new ArrayDeque<>();
        queue.add(root);
        visited.add(root.name);
        while (!queue.isEmpty()) {
            ClassNode cur = queue.poll();
            result.add(cur);
            if (cur.superName != null && !"java/lang/Object".equals(cur.superName) && visited.add(cur.superName)) {
                ClassNode sup = loadClassNode(cur.superName);
                if (sup != null) {
                    queue.add(sup);
                }
            }
            if (cur.interfaces != null) {
                for (String iface : cur.interfaces) {
                    if (iface != null && visited.add(iface)) {
                        ClassNode ifNode = loadClassNode(iface);
                        if (ifNode != null) {
                            queue.add(ifNode);
                        }
                    }
                }
            }
        }
        return result;
    }

    private ClassNode loadClassNode(String className) {
        if (className == null || className.isBlank()) {
            return null;
        }
        String internal = className.replace('.', '/');
        try {
            var service = MixinService.getService();
            if (service != null && service.getBytecodeProvider() != null) {
                return service.getBytecodeProvider().getClassNode(internal.replace('/', '.'), false);
            }
        } catch (Throwable ignored) {
        }
        ClassLoader[] loaders = {
                BridgeMixinGuardPlugin.class.getClassLoader(),
                Thread.currentThread().getContextClassLoader()
        };
        for (ClassLoader cl : loaders) {
            if (cl == null) {
                continue;
            }
            try (InputStream in = cl.getResourceAsStream(internal + ".class")) {
                if (in != null) {
                    ClassNode cn = new ClassNode();
                    new ClassReader(in.readAllBytes()).accept(cn, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                    return cn;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private boolean isMinecraftClasspathReadable() {
        Boolean cached = mcClasspathReadable;
        if (cached != null) {
            return cached;
        }
        boolean readable = loadClassNode("net/minecraft/MinecraftVersion") != null
                || loadClassNode("net/minecraft/world/level/Level") != null;
        mcClasspathReadable = readable;
        return readable;
    }

    private static boolean isMinecraftTarget(String className) {
        if (className == null) {
            return false;
        }
        String norm = className.replace('.', '/');
        return norm.startsWith("net/minecraft/") || norm.startsWith("com/mojang/");
    }

    private static List<AnnotationNode> allAnnotations(List<AnnotationNode> a, List<AnnotationNode> b) {
        if (a == null && b == null) {
            return Collections.emptyList();
        }
        List<AnnotationNode> out = new ArrayList<>((a != null ? a.size() : 0) + (b != null ? b.size() : 0));
        if (a != null) {
            out.addAll(a);
        }
        if (b != null) {
            out.addAll(b);
        }
        return out;
    }

    private static AnnotationNode findAnnotation(List<AnnotationNode> anns, String desc) {
        for (AnnotationNode an : anns) {
            if (desc.equals(an.desc)) {
                return an;
            }
        }
        return null;
    }

    private static String getStringAttr(AnnotationNode an, String attrName) {
        if (an.values == null) {
            return null;
        }
        for (int i = 0; i + 1 < an.values.size(); i += 2) {
            if (attrName.equals(an.values.get(i)) && an.values.get(i + 1) instanceof String s) {
                return s;
            }
        }
        return null;
    }

    private static List<String> getAliases(AnnotationNode an) {
        return getStringOrArrayAttr(an, "aliases");
    }

    private static List<String> getStringOrArrayAttr(AnnotationNode an, String attrName) {
        if (an.values == null) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i + 1 < an.values.size(); i += 2) {
            if (!attrName.equals(an.values.get(i))) {
                continue;
            }
            Object val = an.values.get(i + 1);
            if (val instanceof String s) {
                out.add(s);
            } else if (val instanceof List<?> list) {
                for (Object elem : list) {
                    if (elem instanceof String s) {
                        out.add(s);
                    }
                }
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> loadMixinRefmap(String refmapPath, String mixinInternal) {
        if (refmapPath == null || refmapPath.isBlank()) {
            return Collections.emptyMap();
        }
        Map<String, Map<String, String>> byMixin = REFMAP_CACHE.computeIfAbsent(refmapPath, path -> {
            try (InputStream in = BridgeMixinGuardPlugin.class.getClassLoader().getResourceAsStream(path)) {
                if (in == null) {
                    return Collections.emptyMap();
                }
                Map<String, Object> root = MiniJson.parseObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                Map<String, Map<String, String>> parsed = new HashMap<>();
                Object mappingsObj = root.get("mappings");
                if (mappingsObj instanceof Map<?, ?> mMap) {
                    for (Map.Entry<?, ?> e : mMap.entrySet()) {
                        if (e.getKey() != null && e.getValue() instanceof Map<?, ?> inner) {
                            Map<String, String> flat = new HashMap<>();
                            for (Map.Entry<?, ?> ie : inner.entrySet()) {
                                if (ie.getKey() != null && ie.getValue() instanceof String s) {
                                    flat.put(String.valueOf(ie.getKey()), s);
                                }
                            }
                            parsed.put(String.valueOf(e.getKey()), flat);
                        }
                    }
                }
                return parsed;
            } catch (Throwable ignored) {
                return Collections.emptyMap();
            }
        });
        Map<String, String> map = byMixin.get(mixinInternal);
        return map != null ? map : Collections.emptyMap();
    }

    private static MetaEntry resolveMeta(String mixinPackage) {
        if (mixinPackage == null) {
            return null;
        }
        String normalized = mixinPackage.endsWith(".")
                ? mixinPackage.substring(0, mixinPackage.length() - 1)
                : mixinPackage;
        MetaEntry cached = META_CACHE.get(normalized);
        if (cached != null) {
            return cached;
        }
        META_CACHE.putAll(loadAllMetadata());
        return META_CACHE.get(normalized);
    }

    private static Map<String, MetaEntry> loadAllMetadata() {
        Map<String, MetaEntry> result = new ConcurrentHashMap<>();
        try {
            ClassLoader cl = BridgeMixinGuardPlugin.class.getClassLoader();
            if (cl == null) {
                return result;
            }
            Enumeration<URL> resources = cl.getResources(META_RESOURCE);
            while (resources.hasMoreElements()) {
                URL url = resources.nextElement();
                try (InputStream in = url.openStream()) {
                    Map<String, Object> root = MiniJson.parseObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                    for (Map.Entry<String, Object> entry : root.entrySet()) {
                        if (entry.getValue() instanceof Map<?, ?> valMap) {
                            String plugin = MiniJson.asString(valMap.get("delegatePlugin"));
                            String refmap = MiniJson.asString(valMap.get("refmap"));
                            result.put(entry.getKey(), new MetaEntry(plugin, refmap));
                        }
                    }
                } catch (IOException ignored) {
                }
            }
        } catch (IOException ignored) {
        }
        return result;
    }

    private static void logSkip(String mixinClassName, String reason) {
        if (LOGGED_SKIPS.add(mixinClassName)) {
            System.out.println("[ErlikBridger/MixinGuard] Skipped incompatible mixin " + mixinClassName + " (" + reason + ")");
        }
    }
}
