package io.github.mcbridge.transform;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;

/**
 * {@link ClassWriter} that resolves supertypes through {@link ClassHierarchyIndex} instead of
 * triggering {@link Class#forName(String)} initialization during AOT/pre-launch translation.
 */
public final class SafeFrameClassWriter extends ClassWriter {

    private final ClassHierarchyIndex hierarchyIndex;

    public SafeFrameClassWriter(int flags, ClassHierarchyIndex hierarchyIndex) {
        super(flags);
        this.hierarchyIndex = hierarchyIndex != null ? hierarchyIndex : new ClassHierarchyIndex(null);
    }

    public SafeFrameClassWriter(ClassReader reader, int flags, ClassHierarchyIndex hierarchyIndex) {
        super(reader, flags);
        this.hierarchyIndex = hierarchyIndex != null ? hierarchyIndex : new ClassHierarchyIndex(null);
    }

    @Override
    protected String getCommonSuperClass(String type1, String type2) {
        try {
            return hierarchyIndex.getCommonSuperClass(type1, type2);
        } catch (RuntimeException ignored) {
            return "java/lang/Object";
        }
    }
}
