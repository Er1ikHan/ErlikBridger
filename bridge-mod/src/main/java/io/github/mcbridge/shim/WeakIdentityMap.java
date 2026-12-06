package io.github.mcbridge.shim;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Thread-safe weak-key map using reference identity ({@code ==} and
 * {@link System#identityHashCode(Object)}) instead of {@code equals()}/{@code hashCode()}.
 *
 * <p>Essential for Minecraft 26.3 entities whose {@code hashCode()} delegates to
 * {@code Entity.getId()} and throws {@code IllegalStateException} when called before entity ID
 * assignment (e.g. during entity construction).
 */
public final class WeakIdentityMap<K, V> {

    private final ConcurrentHashMap<IdentityWeakKey<K>, V> backing = new ConcurrentHashMap<>();
    private final ReferenceQueue<K> queue = new ReferenceQueue<>();

    public V get(K key) {
        if (key == null) {
            return null;
        }
        return backing.get(new IdentityWeakKey<>(key, null));
    }

    public boolean containsKey(K key) {
        return get(key) != null;
    }

    public V put(K key, V value) {
        if (key == null || value == null) {
            return null;
        }
        expungeStaleEntries();
        return backing.put(new IdentityWeakKey<>(key, queue), value);
    }

    public V remove(K key) {
        if (key == null) {
            return null;
        }
        expungeStaleEntries();
        return backing.remove(new IdentityWeakKey<>(key, null));
    }

    public V computeIfAbsent(K key, Function<? super K, ? extends V> mappingFunction) {
        if (key == null || mappingFunction == null) {
            return null;
        }
        V existing = get(key);
        if (existing != null) {
            return existing;
        }
        expungeStaleEntries();
        V created = mappingFunction.apply(key);
        if (created == null) {
            return null;
        }
        V raced = backing.putIfAbsent(new IdentityWeakKey<>(key, queue), created);
        return raced != null ? raced : created;
    }

    public void clear() {
        backing.clear();
        while (queue.poll() != null) {
            // Drain queue.
        }
    }

    private void expungeStaleEntries() {
        Object ref;
        while ((ref = queue.poll()) != null) {
            if (ref instanceof IdentityWeakKey<?> keyRef) {
                backing.remove(keyRef);
            }
        }
    }

    private static final class IdentityWeakKey<K> extends WeakReference<K> {
        private final int identityHash;

        IdentityWeakKey(K referent, ReferenceQueue<K> queue) {
            super(referent, queue);
            this.identityHash = System.identityHashCode(referent);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof IdentityWeakKey<?> other) || this.identityHash != other.identityHash) {
                return false;
            }
            K mine = this.get();
            return mine != null && mine == other.get();
        }
    }
}
