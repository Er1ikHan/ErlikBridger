package io.github.mcbridge.shim.external;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight bundled bridges for small common libraries expected on Forge/NeoForge mod classpaths
 * (Twilight Forest's {@code BeanContext} DI library, {@code ArtifactVersion}, {@code NightConfig},
 * {@code plexus StringUtils}) so mods link and execute cleanly without external dependency JARs.
 */
public final class LegacyExternalLibsBridge {

    private LegacyExternalLibsBridge() {}

    // ===================== TAMAIZED BEANIFICATION DI =====================

    @Retention(RetentionPolicy.RUNTIME)
    public @interface Component {
        String value() default "";
        io.github.mcbridge.shim.forge.LegacyDistBridge[] dist() default {};
    }
    @Retention(RetentionPolicy.RUNTIME) public @interface Configurable { String value() default ""; }
    @Retention(RetentionPolicy.RUNTIME) public @interface Autowired {}
    @Retention(RetentionPolicy.RUNTIME) public @interface PostConstruct {}

    public static final class BeanContext {
        private static final Map<Class<?>, Object> SINGLETONS = new ConcurrentHashMap<>();
        private static final Set<String> INITIALIZED_PACKAGES = Collections.newSetFromMap(new ConcurrentHashMap<>());
        private static final Set<Class<?>> BOOTSTRAPPED_MOD_BUS_COMPONENTS = Collections.newSetFromMap(new ConcurrentHashMap<>());
        private static final Set<Class<?>> BOOTSTRAPPED_CLIENT_MOD_BUS_COMPONENTS = Collections.newSetFromMap(new ConcurrentHashMap<>());

        private BeanContext() {}

        public static void init() {
            init("");
        }

        public static void init(String basePackage) {
            if (basePackage != null && !basePackage.isBlank()) {
                INITIALIZED_PACKAGES.add(basePackage);
            }
        }

        public static void init(String... basePackages) {
            if (basePackages != null) {
                for (String pkg : basePackages) {
                    init(pkg);
                }
            }
        }

        public static void injectInto(Object instance) {
            if (instance == null) {
                return;
            }
            SINGLETONS.putIfAbsent(instance.getClass(), instance);
            Class<?> cls = instance.getClass();
            injectFields(instance, cls, false);
            for (Method method : cls.getDeclaredMethods()) {
                if (method.getParameterCount() == 0 && method.isAnnotationPresent(PostConstruct.class)) {
                    try {
                        method.setAccessible(true);
                        method.invoke(instance);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        /** Injects static {@code @Autowired} fields on {@code cls}, called at the end of {@code <clinit>}. */
        public static void injectStatic(Class<?> cls) {
            if (cls != null) {
                injectFields(null, cls, true);
            }
        }

        private static void injectFields(Object target, Class<?> cls, boolean onlyStatic) {
            for (Field field : cls.getDeclaredFields()) {
                boolean isStatic = java.lang.reflect.Modifier.isStatic(field.getModifiers());
                if (onlyStatic != isStatic) {
                    continue;
                }
                if (field.getType().isInterface() || field.getType().isPrimitive()) {
                    continue;
                }
                if (field.isAnnotationPresent(Autowired.class) || (!onlyStatic && field.getAnnotations().length > 0)) {
                    try {
                        field.setAccessible(true);
                        if (field.get(target) == null) {
                            Object dep = resolveOrCreate(field.getType());
                            if (dep != null) {
                                field.set(target, dep);
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        @SuppressWarnings("unchecked")
        public static <T> T resolveOrCreate(Class<T> type) {
            if (type == null) {
                return null;
            }
            Object existing = SINGLETONS.get(type);
            if (existing != null) {
                return (T) existing;
            }
            try {
                Constructor<?> ctor = type.getDeclaredConstructor();
                ctor.setAccessible(true);
                Object created = ctor.newInstance();
                Object prev = SINGLETONS.putIfAbsent(type, created);
                Object singleton = prev != null ? prev : created;
                if (prev == null) {
                    injectInto(singleton);
                }
                return (T) singleton;
            } catch (Throwable ignored) {
                return null;
            }
        }

        /**
         * Discovers {@code @Component} classes under {@code <modPkg>/events/} for mods that initialized
         * {@code BeanContext} and invokes their {@code @PostConstruct(IEventBus)} setup hooks before
         * mod-bus registry events fire (e.g. Twilight Forest's {@code RegistrationEvents.setup(IEventBus)}).
         */
        public static void bootstrapModBusComponents(Class<?> modClass, io.github.mcbridge.shim.forge.LegacyEventBusBridge modBus) {
            bootstrapComponentHooks(modClass, modBus, null, "/events/", true, BOOTSTRAPPED_MOD_BUS_COMPONENTS);
        }

        /**
         * Discovers {@code @Component} classes under {@code <modPkg>/client/} and invokes their
         * {@code @PostConstruct(IEventBus[, IEventBus])} hooks before client mod-bus registration events fire
         * (e.g. Twilight Forest's {@code ClientRegistrationEvents.setup(IEventBus)}).
         */
        public static void bootstrapClientModBusComponents(Class<?> modClass, io.github.mcbridge.shim.forge.LegacyEventBusBridge modBus) {
            bootstrapComponentHooks(modClass, modBus, io.github.mcbridge.shim.forge.LegacyEventBusBridge.GLOBAL_BUS,
                    "/client/", false, BOOTSTRAPPED_CLIENT_MOD_BUS_COMPONENTS);
        }

        private static void bootstrapComponentHooks(
                Class<?> modClass,
                io.github.mcbridge.shim.forge.LegacyEventBusBridge modBus,
                io.github.mcbridge.shim.forge.LegacyEventBusBridge globalBus,
                String subPackageSuffix,
                boolean skipClient,
                Set<Class<?>> tracker
        ) {
            if (modClass == null || modBus == null || INITIALIZED_PACKAGES.isEmpty()) {
                return;
            }
            String pkgName = modClass.getPackageName();
            if (pkgName == null || pkgName.isEmpty()) {
                return;
            }
            boolean pkgRegistered = false;
            for (String initPkg : INITIALIZED_PACKAGES) {
                if (initPkg != null && !initPkg.isEmpty()
                        && (pkgName.equals(initPkg) || pkgName.startsWith(initPkg + ".") || initPkg.startsWith(pkgName + "."))) {
                    pkgRegistered = true;
                    break;
                }
            }
            if (!pkgRegistered) {
                return;
            }
            java.security.CodeSource cs = modClass.getProtectionDomain() != null
                    ? modClass.getProtectionDomain().getCodeSource()
                    : null;
            if (cs == null || cs.getLocation() == null) {
                return;
            }
            java.util.List<String> candidateClasses = new java.util.ArrayList<>();
            String subPrefix = pkgName.replace('.', '/') + subPackageSuffix;
            try {
                java.nio.file.Path loc = java.nio.file.Path.of(cs.getLocation().toURI());
                if (java.nio.file.Files.isRegularFile(loc)) {
                    try (java.util.jar.JarFile jf = new java.util.jar.JarFile(loc.toFile())) {
                        java.util.Enumeration<java.util.jar.JarEntry> entries = jf.entries();
                        while (entries.hasMoreElements()) {
                            String name = entries.nextElement().getName();
                            collectEventComponentClass(name, subPrefix, skipClient, candidateClasses);
                        }
                    }
                } else if (java.nio.file.Files.isDirectory(loc)) {
                    java.nio.file.Path targetDir = loc.resolve(subPrefix);
                    if (java.nio.file.Files.isDirectory(targetDir)) {
                        try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(targetDir)) {
                            walk.filter(java.nio.file.Files::isRegularFile).forEach(p -> {
                                String rel = loc.relativize(p).toString().replace('\\', '/');
                                collectEventComponentClass(rel, subPrefix, skipClient, candidateClasses);
                            });
                        }
                    }
                }
            } catch (Throwable ignored) {
                return;
            }
            ClassLoader cl = modClass.getClassLoader();
            for (String className : candidateClasses) {
                try {
                    Class<?> cls = Class.forName(className, false, cl);
                    if (!cls.isAnnotationPresent(Component.class)) {
                        continue;
                    }
                    boolean hasZeroArgPostConstruct = false;
                    java.util.List<Method> busHooks = new java.util.ArrayList<>();
                    for (Method m : cls.getDeclaredMethods()) {
                        if (!m.isAnnotationPresent(PostConstruct.class)) {
                            continue;
                        }
                        int count = m.getParameterCount();
                        Class<?>[] pts = m.getParameterTypes();
                        boolean singleBus = count == 1 && pts[0].isAssignableFrom(io.github.mcbridge.shim.forge.LegacyEventBusBridge.class);
                        boolean dualBus = globalBus != null && count == 2
                                && pts[0].isAssignableFrom(io.github.mcbridge.shim.forge.LegacyEventBusBridge.class)
                                && pts[1].isAssignableFrom(io.github.mcbridge.shim.forge.LegacyEventBusBridge.class);
                        if (count == 0) {
                            hasZeroArgPostConstruct = true;
                        } else if (singleBus || dualBus) {
                            busHooks.add(m);
                        }
                    }
                    if ((busHooks.isEmpty() && !hasZeroArgPostConstruct) || !tracker.add(cls)) {
                        continue;
                    }
                    Object instance = resolveOrCreate(cls);
                    if (instance == null) {
                        continue;
                    }
                    for (Method hook : busHooks) {
                        try {
                            hook.setAccessible(true);
                            if (hook.getParameterCount() == 2 && globalBus != null) {
                                hook.invoke(instance, modBus, globalBus);
                            } else {
                                hook.invoke(instance, modBus);
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }

        private static void collectEventComponentClass(
                String entryName,
                String subPrefix,
                boolean skipClient,
                java.util.List<String> out
        ) {
            if (entryName == null || !entryName.startsWith(subPrefix) || !entryName.endsWith(".class")) {
                return;
            }
            if (entryName.indexOf('$') >= 0 || entryName.contains("/compat/") || (skipClient && entryName.contains("/client/"))) {
                return;
            }
            out.add(entryName.substring(0, entryName.length() - ".class".length()).replace('/', '.'));
        }
    }

    // ===================== MAVEN ARTIFACT VERSION =====================

    public interface ArtifactVersion extends Comparable<ArtifactVersion> {
        int getMajorVersion();
        int getMinorVersion();
        int getIncrementalVersion();
        int getBuildNumber();
        String getQualifier();
        void parseVersion(String version);
    }

    public static class DefaultArtifactVersion implements ArtifactVersion {
        private String unparsed;
        private int major, minor, incremental;
        private String qualifier;

        public DefaultArtifactVersion(String version) {
            parseVersion(version);
        }

        @Override
        public final void parseVersion(String version) {
            this.unparsed = version != null ? version : "0.0.0";
            String core = this.unparsed.split("-", 2)[0];
            this.qualifier = this.unparsed.contains("-") ? this.unparsed.split("-", 2)[1] : null;
            String[] parts = core.split("\\.");
            major = parseInt(parts, 0);
            minor = parseInt(parts, 1);
            incremental = parseInt(parts, 2);
        }

        private static int parseInt(String[] parts, int idx) {
            if (idx >= parts.length) return 0;
            try { return Integer.parseInt(parts[idx].replaceAll("[^0-9].*", "")); }
            catch (NumberFormatException ignored) { return 0; }
        }

        @Override public int getMajorVersion() { return major; }
        @Override public int getMinorVersion() { return minor; }
        @Override public int getIncrementalVersion() { return incremental; }
        @Override public int getBuildNumber() { return 0; }
        @Override public String getQualifier() { return qualifier; }

        @Override
        public int compareTo(ArtifactVersion other) {
            if (other == null) return 1;
            int c = Integer.compare(major, other.getMajorVersion());
            if (c != 0) return c;
            c = Integer.compare(minor, other.getMinorVersion());
            if (c != 0) return c;
            return Integer.compare(incremental, other.getIncrementalVersion());
        }

        @Override
        public String toString() {
            return unparsed;
        }
    }

    public static ArtifactVersion versionFromFabricMod(ModContainer container) {
        String ver = container != null ? container.getMetadata().getVersion().getFriendlyString() : "0.0.0";
        return new DefaultArtifactVersion(ver);
    }

    public static ArtifactVersion versionForModId(String modId) {
        return FabricLoader.getInstance()
                .getModContainer(modId)
                .map(LegacyExternalLibsBridge::versionFromFabricMod)
                .orElseGet(() -> new DefaultArtifactVersion("0.0.0"));
    }

    // ===================== NIGHTCONFIG & PLEXUS =====================

    public interface UnmodifiableConfig {
        <T> T get(String path);
        boolean contains(String path);
        Set<? extends Entry> entrySet();
        Map<String, Object> valueMap();

        interface Entry {
            String getKey();
            <T> T getValue();
        }
    }

    public static final class StringUtils {
        private StringUtils() {}
        public static String capitalise(String s) {
            if (s == null || s.isEmpty()) return s;
            return Character.toUpperCase(s.charAt(0)) + s.substring(1);
        }
        public static boolean isBlank(String s) { return s == null || s.trim().isEmpty(); }
        public static boolean isNotBlank(String s) { return !isBlank(s); }
    }
}
