package at.esoren.vystormboards;

import java.util.AbstractMap;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Insertion-ordered map for data that is read on many threads (Folia) and changed rarely (load, reload, edits):
 * every change copies the current {@link LinkedHashMap} and swaps it in, so readers always iterate a complete,
 * unchanging snapshot in boards.yml order without a lock. Views are read-only; change the map through its methods.
 */
final class CopyOnWriteMap<K, V> extends AbstractMap<K, V> {
    private volatile Map<K, V> snapshot = Collections.emptyMap();

    @Override public Set<Entry<K, V>> entrySet() { return snapshot.entrySet(); }
    @Override public int size() { return snapshot.size(); }
    @Override public boolean isEmpty() { return snapshot.isEmpty(); }
    @Override public boolean containsKey(Object key) { return snapshot.containsKey(key); }
    @Override public V get(Object key) { return snapshot.get(key); }

    @Override public synchronized V put(K key, V value) {
        Map<K, V> next = new LinkedHashMap<>(snapshot);
        V old = next.put(key, value);
        snapshot = Collections.unmodifiableMap(next);
        return old;
    }

    @Override public synchronized V remove(Object key) {
        if (!snapshot.containsKey(key)) return null;
        Map<K, V> next = new LinkedHashMap<>(snapshot);
        V old = next.remove(key);
        snapshot = Collections.unmodifiableMap(next);
        return old;
    }

    @Override public synchronized void putAll(Map<? extends K, ? extends V> values) {
        Map<K, V> next = new LinkedHashMap<>(snapshot);
        next.putAll(values);
        snapshot = Collections.unmodifiableMap(next);
    }

    @Override public synchronized void clear() { snapshot = Collections.emptyMap(); }
}
