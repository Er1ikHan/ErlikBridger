package io.github.mcbridge.shim.forge;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Runtime bridge for Forge/NeoForge mod-bus lifecycle events and extension points:
 * {@code IExtensionPoint}, {@code IModBusEvent}, {@code ParallelDispatchEvent},
 * {@code FMLCommonSetupEvent}, {@code FMLClientSetupEvent},
 * {@code InterModEnqueueEvent}, {@code InterModProcessEvent},
 * {@code FMLDedicatedServerSetupEvent}, and {@code FMLLoadCompleteEvent}.
 */
public final class LegacyLifecycleEventsBridge {

    private LegacyLifecycleEventsBridge() {}

    /** Interface stand-in for Forge/NeoForge {@code IExtensionPoint}. */
    public interface IExtensionPoint {
        record DisplayTest(Supplier<String> suppliedVersion, java.util.function.BiPredicate<String, Boolean> remoteVersionTest)
                implements IExtensionPoint {}
    }

    /** Marker interface stand-in for Forge/NeoForge {@code IModBusEvent}. */
    public interface IModBusEvent {}

    /** Bridge base class for {@code net.neoforged.fml.event.lifecycle.ParallelDispatchEvent} and Forge equivalent. */
    public static class ParallelDispatchEvent extends LegacyModBusEventsBridge.Event implements IModBusEvent {
        public CompletableFuture<Void> enqueueWork(Runnable work) {
            if (work == null) {
                return CompletableFuture.completedFuture(null);
            }
            try {
                work.run();
                return CompletableFuture.completedFuture(null);
            } catch (Throwable t) {
                return CompletableFuture.failedFuture(t);
            }
        }

        public <T> CompletableFuture<T> enqueueWork(Supplier<T> work) {
            if (work == null) {
                return CompletableFuture.completedFuture(null);
            }
            try {
                return CompletableFuture.completedFuture(work.get());
            } catch (Throwable t) {
                return CompletableFuture.failedFuture(t);
            }
        }
    }

    public static class FMLCommonSetupEvent extends ParallelDispatchEvent {}

    public static class FMLClientSetupEvent extends ParallelDispatchEvent {}

    public static class FMLDedicatedServerSetupEvent extends ParallelDispatchEvent {}

    public static class InterModEnqueueEvent extends ParallelDispatchEvent {}

    public static class InterModProcessEvent extends ParallelDispatchEvent {
        public java.util.stream.Stream<Object> getIMCStream() {
            return java.util.stream.Stream.empty();
        }

        public java.util.stream.Stream<Object> getIMCStream(java.util.function.Predicate<String> methodFilter) {
            return java.util.stream.Stream.empty();
        }
    }

    public static class FMLLoadCompleteEvent extends ParallelDispatchEvent {}
}
