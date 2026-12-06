package io.github.mcbridge.shim.forge;

import org.apache.commons.lang3.tuple.Pair;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Runtime bridge for Forge/NeoForge configuration classes:
 * {@code IConfigSpec}, {@code ModConfigSpec} / {@code ForgeConfigSpec},
 * {@code ModConfig$Type}, {@code ModConfig}, and {@code ModConfigEvent}.
 */
public final class LegacyConfigBridge {

    private LegacyConfigBridge() {}

    /** Interface stand-in for {@code net.neoforged.fml.config.IConfigSpec} and Forge {@code IConfigSpec}. */
    public interface IConfigSpec {
        default boolean isLoaded() {
            return true;
        }

        default void save() {}
    }

    /** Enum stand-in for {@code ModConfig$Type}. */
    public enum ModConfigType {
        COMMON,
        CLIENT,
        SERVER,
        STARTUP
    }

    /** Stand-in for {@code net.neoforged.fml.config.ModConfig} and Forge {@code ModConfig}. */
    public static final class ModConfig {
        private final ModConfigType type;
        private final IConfigSpec spec;
        private final String modId;
        private final String fileName;

        public ModConfig(ModConfigType type, IConfigSpec spec, String modId) {
            this(type, spec, modId, (modId != null ? modId : "mod") + "-config.toml");
        }

        public ModConfig(ModConfigType type, IConfigSpec spec, String modId, String fileName) {
            this.type = type != null ? type : ModConfigType.COMMON;
            this.spec = spec;
            this.modId = modId != null ? modId : "unknown";
            this.fileName = fileName;
        }

        public ModConfigType getType() {
            return type;
        }

        public IConfigSpec getSpec() {
            return spec;
        }

        public String getModId() {
            return modId;
        }

        public String getFileName() {
            return fileName;
        }
    }

    /** Stand-in hierarchy for {@code ModConfigEvent}, {@code ModConfigEvent$Loading}, {@code ModConfigEvent$Reloading}. */
    public static class ModConfigEvent implements LegacyLifecycleEventsBridge.IModBusEvent {
        private final ModConfig config;

        public ModConfigEvent(ModConfig config) {
            this.config = config;
        }

        public ModConfig getConfig() {
            return config;
        }

        public static class Loading extends ModConfigEvent {
            public Loading(ModConfig config) {
                super(config);
            }
        }

        public static class Reloading extends ModConfigEvent {
            public Reloading(ModConfig config) {
                super(config);
            }
        }

        public static class Unloading extends ModConfigEvent {
            public Unloading(ModConfig config) {
                super(config);
            }
        }
    }

    /** Stand-in for {@code ModConfigSpec} / {@code ForgeConfigSpec}. */
    public static class ModConfigSpec implements IConfigSpec {
        private final Map<List<String>, ConfigValue<?>> values;
        private volatile boolean loaded = true;

        ModConfigSpec(Map<List<String>, ConfigValue<?>> values) {
            this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        }

        @Override
        public boolean isLoaded() {
            return loaded;
        }

        public void markLoaded(boolean loaded) {
            this.loaded = loaded;
        }

        @Override
        public void save() {
            // In-memory values are already updated on set().
        }

        public Map<List<String>, ConfigValue<?>> allValues() {
            return values;
        }

        public Object getValues() {
            return values;
        }

        public static class Builder {
            private final Deque<String> pathStack = new ArrayDeque<>();
            private final Map<List<String>, ConfigValue<?>> entries = new LinkedHashMap<>();

            public Builder comment(String comment) {
                return this;
            }

            public Builder comment(String... comments) {
                return this;
            }

            public Builder translation(String translationKey) {
                return this;
            }

            public Builder worldRestart() {
                return this;
            }

            public Builder gameRestart() {
                return this;
            }

            public Builder push(String path) {
                if (path != null && !path.isEmpty()) {
                    for (String seg : path.split("\\.")) {
                        if (!seg.isEmpty()) {
                            pathStack.addLast(seg);
                        }
                    }
                }
                return this;
            }

            public Builder push(List<String> path) {
                if (path != null) {
                    for (String seg : path) {
                        if (seg != null && !seg.isEmpty()) {
                            pathStack.addLast(seg);
                        }
                    }
                }
                return this;
            }

            public Builder pop() {
                if (!pathStack.isEmpty()) {
                    pathStack.removeLast();
                }
                return this;
            }

            public Builder pop(int count) {
                for (int i = 0; i < count && !pathStack.isEmpty(); i++) {
                    pathStack.removeLast();
                }
                return this;
            }

            public <T> ConfigValue<T> define(String path, T defaultValue) {
                return registerValue(path, new ConfigValue<>(fullPath(path), defaultValue, Objects::nonNull));
            }

            public <T> ConfigValue<T> define(String path, T defaultValue, Predicate<Object> validator) {
                return registerValue(path, new ConfigValue<>(fullPath(path), defaultValue, validator));
            }

            public BooleanValue define(String path, boolean defaultValue) {
                return registerValue(path, new BooleanValue(fullPath(path), defaultValue));
            }

            public IntValue defineInRange(String path, int defaultValue, int min, int max) {
                return registerValue(path, new IntValue(fullPath(path), defaultValue, min, max));
            }

            public DoubleValue defineInRange(String path, double defaultValue, double min, double max) {
                return registerValue(path, new DoubleValue(fullPath(path), defaultValue, min, max));
            }

            public LongValue defineInRange(String path, long defaultValue, long min, long max) {
                return registerValue(path, new LongValue(fullPath(path), defaultValue, min, max));
            }

            public <V extends Enum<V>> EnumValue<V> defineEnum(String path, V defaultValue) {
                return registerValue(path, new EnumValue<>(fullPath(path), defaultValue));
            }

            public <V extends Enum<V>> EnumValue<V> defineEnum(String path, V defaultValue, Predicate<Object> validator) {
                return registerValue(path, new EnumValue<>(fullPath(path), defaultValue));
            }

            @SafeVarargs
            public final <V extends Enum<V>> EnumValue<V> defineEnum(String path, V defaultValue, V... acceptableValues) {
                return registerValue(path, new EnumValue<>(fullPath(path), defaultValue));
            }

            public <T> ConfigValue<List<? extends T>> defineList(String path, List<? extends T> defaultValue, Predicate<Object> elementValidator) {
                return registerValue(path, new ConfigValue<>(fullPath(path), copyList(defaultValue), null));
            }

            public <T> ConfigValue<List<? extends T>> defineList(String path, List<? extends T> defaultValue, Supplier<T> newElementSupplier, Predicate<Object> elementValidator) {
                return registerValue(path, new ConfigValue<>(fullPath(path), copyList(defaultValue), null));
            }

            public <T> ConfigValue<List<? extends T>> defineListAllowEmpty(String path, List<? extends T> defaultValue, Predicate<Object> elementValidator) {
                return registerValue(path, new ConfigValue<>(fullPath(path), copyList(defaultValue), null));
            }

            public <T> ConfigValue<List<? extends T>> defineListAllowEmpty(String path, List<? extends T> defaultValue, Supplier<T> newElementSupplier, Predicate<Object> elementValidator) {
                return registerValue(path, new ConfigValue<>(fullPath(path), copyList(defaultValue), null));
            }

            public <T> ConfigValue<List<? extends T>> defineListAllowEmpty(List<String> path, Supplier<List<? extends T>> defaultSupplier, Predicate<Object> elementValidator) {
                List<? extends T> def = defaultSupplier != null ? defaultSupplier.get() : List.of();
                return registerPathValue(path, new ConfigValue<>(copyList(path), copyList(def), null));
            }

            public <T> ConfigValue<List<? extends T>> defineList(List<String> path, Supplier<List<? extends T>> defaultSupplier, Predicate<Object> elementValidator) {
                return defineListAllowEmpty(path, defaultSupplier, elementValidator);
            }

            public <T> ConfigValue<T> define(List<String> path, T defaultValue) {
                return registerPathValue(path, new ConfigValue<>(copyList(path), defaultValue, Objects::nonNull));
            }

            public <T> ConfigValue<T> define(List<String> path, Supplier<T> defaultSupplier, Predicate<Object> validator) {
                T def = defaultSupplier != null ? defaultSupplier.get() : null;
                return registerPathValue(path, new ConfigValue<>(copyList(path), def, validator));
            }

            public BooleanValue define(List<String> path, boolean defaultValue) {
                return registerPathValue(path, new BooleanValue(copyList(path), defaultValue));
            }

            public IntValue defineInRange(List<String> path, int defaultValue, int min, int max) {
                return registerPathValue(path, new IntValue(copyList(path), defaultValue, min, max));
            }

            public DoubleValue defineInRange(List<String> path, double defaultValue, double min, double max) {
                return registerPathValue(path, new DoubleValue(copyList(path), defaultValue, min, max));
            }

            public <V extends Enum<V>> EnumValue<V> defineEnum(List<String> path, V defaultValue) {
                return registerPathValue(path, new EnumValue<>(copyList(path), defaultValue));
            }

            private <V extends ConfigValue<?>> V registerPathValue(List<String> path, V val) {
                entries.put(val.getPath(), val);
                return val;
            }

            public ModConfigSpec build() {
                return new ModConfigSpec(entries);
            }

            public <T> Pair<T, ModConfigSpec> configure(Function<Builder, T> consumer) {
                T instance = consumer.apply(this);
                return Pair.of(instance, build());
            }

            private List<String> fullPath(String leaf) {
                List<String> list = new ArrayList<>(pathStack);
                if (leaf != null && !leaf.isEmpty()) {
                    for (String seg : leaf.split("\\.")) {
                        if (!seg.isEmpty()) {
                            list.add(seg);
                        }
                    }
                }
                return Collections.unmodifiableList(list);
            }

            private <V extends ConfigValue<?>> V registerValue(String ignored, V val) {
                entries.put(val.getPath(), val);
                return val;
            }

            private static <T> List<T> copyList(List<? extends T> src) {
                return src == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(src));
            }
        }

        public static class ConfigValue<T> implements Supplier<T> {
            private final List<String> path;
            private final T defaultValue;
            private final Predicate<Object> validator;
            private volatile T currentValue;

            ConfigValue(List<String> path, T defaultValue, Predicate<Object> validator) {
                this.path = path;
                this.defaultValue = defaultValue;
                this.currentValue = defaultValue;
                this.validator = validator;
            }

            @Override
            public T get() {
                return currentValue != null ? currentValue : defaultValue;
            }

            public T getDefault() {
                return defaultValue;
            }

            public void set(T value) {
                if (value == null) {
                    this.currentValue = defaultValue;
                    return;
                }
                if (validator == null || validator.test(value)) {
                    this.currentValue = value;
                }
            }

            public List<String> getPath() {
                return path;
            }

            public void save() {
                // Value is persisted in this ConfigValue holder.
            }
        }

        public static final class BooleanValue extends ConfigValue<Boolean> implements BooleanSupplier {
            BooleanValue(List<String> path, boolean defaultValue) {
                super(path, defaultValue, v -> v instanceof Boolean);
            }

            @Override
            public boolean getAsBoolean() {
                return Boolean.TRUE.equals(get());
            }
        }

        public static final class IntValue extends ConfigValue<Integer> {
            private final int min;
            private final int max;

            IntValue(List<String> path, int defaultValue, int min, int max) {
                super(path, defaultValue, v -> v instanceof Number);
                this.min = Math.min(min, max);
                this.max = Math.max(min, max);
            }

            public int getAsInt() {
                Integer v = get();
                return v != null ? Math.max(min, Math.min(max, v)) : getDefault();
            }
        }

        public static final class DoubleValue extends ConfigValue<Double> {
            private final double min;
            private final double max;

            DoubleValue(List<String> path, double defaultValue, double min, double max) {
                super(path, defaultValue, v -> v instanceof Number);
                this.min = Math.min(min, max);
                this.max = Math.max(min, max);
            }

            public double getAsDouble() {
                Double v = get();
                return v != null ? Math.max(min, Math.min(max, v)) : getDefault();
            }
        }

        public static final class LongValue extends ConfigValue<Long> {
            private final long min;
            private final long max;

            LongValue(List<String> path, long defaultValue, long min, long max) {
                super(path, defaultValue, v -> v instanceof Number);
                this.min = Math.min(min, max);
                this.max = Math.max(min, max);
            }

            public long getAsLong() {
                Long v = get();
                return v != null ? Math.max(min, Math.min(max, v)) : getDefault();
            }
        }

        public static final class EnumValue<E extends Enum<E>> extends ConfigValue<E> {
            EnumValue(List<String> path, E defaultValue) {
                super(path, defaultValue, v -> defaultValue != null && defaultValue.getDeclaringClass().isInstance(v));
            }
        }
    }
}
