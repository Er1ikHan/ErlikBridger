package io.github.mcbridge.agent;

import io.github.mcbridge.transform.BridgeCoordinator;
import io.github.mcbridge.transform.BridgeMappingsRegistry;
import io.github.mcbridge.transform.ModJarTransformer;
import io.github.mcbridge.transform.ModJarTransformer.JarTransformReport;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Runtime hook woven into {@code DirectoryModCandidateFinder.findCandidates} when attached via
 * {@code -javaagent}. Intercepts discovered jars before {@code ModDiscoverer} parses their metadata
 * and substitutes transformed 26.3-ready cached jars when lower-version or Forge/NeoForge mods are found.
 */
public final class AgentDiscoveryHook {

    private static final String CONSUMER_IFACE = "net.fabricmc.loader.impl.discovery.ModCandidateFinder$ModCandidateConsumer";
    private static volatile ModJarTransformer transformer;

    private AgentDiscoveryHook() {}

    public static Object wrapConsumer(Object originalConsumer) {
        if (originalConsumer == null) {
            return null;
        }
        try {
            ClassLoader cl = originalConsumer.getClass().getClassLoader();
            Class<?> consumerType = Class.forName(CONSUMER_IFACE, false, cl);
            return Proxy.newProxyInstance(
                    cl,
                    new Class<?>[]{consumerType},
                    (proxy, method, args) -> invokeDelegated(originalConsumer, method, args)
            );
        } catch (ClassNotFoundException e) {
            return originalConsumer;
        }
    }

    private static Object invokeDelegated(Object delegate, Method method, Object[] args) throws Throwable {
        if ("accept".equals(method.getName()) && args != null && args.length == 2 && args[1] instanceof Boolean requiresRemap) {
            if (args[0] instanceof Path singlePath) {
                TransformedCandidate result = processPath(singlePath, requiresRemap);
                try {
                    return method.invoke(delegate, result.path(), result.requiresRemap());
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
            if (args[0] instanceof List<?> rawList) {
                List<Path> updated = new ArrayList<>(rawList.size());
                boolean remapFlag = requiresRemap;
                for (Object item : rawList) {
                    if (item instanceof Path p) {
                        TransformedCandidate result = processPath(p, remapFlag);
                        updated.add(result.path());
                        remapFlag = result.requiresRemap();
                    }
                }
                try {
                    return method.invoke(delegate, updated, remapFlag);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        }
        try {
            return method.invoke(delegate, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private record TransformedCandidate(Path path, boolean requiresRemap) {}

    private static TransformedCandidate processPath(Path candidate, boolean originalRequiresRemap) {
        try {
            if (candidate == null || candidate.toString().contains(".mc-bridge-cache")) {
                return new TransformedCandidate(candidate, originalRequiresRemap);
            }
            if (BridgeCoordinator.isSelfJar(candidate)) {
                return new TransformedCandidate(candidate, originalRequiresRemap);
            }
            Path modsDir = candidate.getParent();
            if (modsDir == null) {
                return new TransformedCandidate(candidate, originalRequiresRemap);
            }
            ModJarTransformer active = getOrInitTransformer(modsDir.getParent());
            JarTransformReport report = active.transformIfNeeded(candidate, BridgeCoordinator.cacheDirForMods(modsDir));
            if (report.transformed()) {
                BridgeCoordinator.recordReport(report);
                System.out.printf("[mc-bridge/agent] Pre-resolved %s (%s, mc=%s, modified=%d classes)%n",
                        candidate.getFileName(), report.loaderFlavor(), report.detectedMcVersion(), report.modifiedClasses());
                return new TransformedCandidate(report.outputJar(), false);
            }
        } catch (Throwable t) {
            System.err.println("[mc-bridge/agent] Warning transforming candidate " + candidate + ": " + t.getMessage());
        }
        return new TransformedCandidate(candidate, originalRequiresRemap);
    }

    private static ModJarTransformer getOrInitTransformer(Path gameDir) {
        ModJarTransformer current = transformer;
        if (current != null) {
            return current;
        }
        synchronized (AgentDiscoveryHook.class) {
            if (transformer == null) {
                BridgeMappingsRegistry registry = BridgeCoordinator.createRegistry(gameDir, AgentDiscoveryHook.class.getClassLoader());
                transformer = new ModJarTransformer(registry, AgentDiscoveryHook.class.getClassLoader());
            }
            return transformer;
        }
    }
}
