package io.github.mcbridge.agent;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;

/**
 * Optional Java agent entry point bundled directly into {@code mc-bridge}. When launched with
 * {@code -javaagent:mods/mc-bridge-<version>.jar}, it hooks Fabric's
 * {@code DirectoryModCandidateFinder} before {@code ModDiscoverer} and {@code ModResolver} run,
 * allowing lower-version Fabric and Forge/NeoForge mods placed directly in {@code mods/} to work
 * on Launch #1 without restarts.
 */
public final class BridgePremain {

    private static final String TARGET_INTERNAL = "net/fabricmc/loader/impl/discovery/DirectoryModCandidateFinder";
    private static final String CONSUMER_INTERNAL = "net/fabricmc/loader/impl/discovery/ModCandidateFinder$ModCandidateConsumer";

    private BridgePremain() {}

    public static void premain(String args, Instrumentation inst) {
        install(inst);
    }

    public static void agentmain(String args, Instrumentation inst) {
        install(inst);
    }

    private static void install(Instrumentation inst) {
        System.setProperty("mc_bridge.agent.active", "true");
        inst.addTransformer(new DiscoveryClassTransformer(), false);
        System.out.println("[mc-bridge/agent] Pre-ModResolver discovery hook installed");
    }

    /** Exposed for unit testing bytecode weaving cleanly without needing a live JVM agent launch. */
    public static byte[] weaveDirectoryCandidateFinder(byte[] classBytes) {
        ClassReader reader = new ClassReader(classBytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        ClassVisitor cv = new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (mv != null && "findCandidates".equals(name) && ("(L" + CONSUMER_INTERNAL + ";)V").equals(descriptor)) {
                    return new MethodVisitor(Opcodes.ASM9, mv) {
                        @Override
                        public void visitCode() {
                            super.visitCode();
                            super.visitVarInsn(Opcodes.ALOAD, 1);
                            super.visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    "io/github/mcbridge/agent/AgentDiscoveryHook",
                                    "wrapConsumer",
                                    "(Ljava/lang/Object;)Ljava/lang/Object;",
                                    false
                            );
                            super.visitTypeInsn(Opcodes.CHECKCAST, CONSUMER_INTERNAL);
                            super.visitVarInsn(Opcodes.ASTORE, 1);
                        }
                    };
                }
                return mv;
            }
        };
        reader.accept(cv, ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static final class DiscoveryClassTransformer implements ClassFileTransformer {
        @Override
        public byte[] transform(
                ClassLoader loader,
                String className,
                Class<?> classBeingRedefined,
                ProtectionDomain protectionDomain,
                byte[] classfileBuffer
        ) {
            if (TARGET_INTERNAL.equals(className)) {
                return weaveDirectoryCandidateFinder(classfileBuffer);
            }
            return null;
        }
    }
}
