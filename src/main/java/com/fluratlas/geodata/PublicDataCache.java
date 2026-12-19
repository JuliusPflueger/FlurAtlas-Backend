package com.fluratlas.geodata;

import java.time.Instant;
import java.util.LinkedHashMap;

final class PublicDataCache<K, V> {
    private record Entry<V>(V value, Instant expiresAt) {}

    private final LinkedHashMap<K, Entry<V>> values = new LinkedHashMap<>(16, 0.75f, true);
    private final int limit;
    private final int ttlSeconds;

    PublicDataCache(int limit, int ttlSeconds) {
        this.limit = limit;
        this.ttlSeconds = ttlSeconds;
    }

    synchronized V get(K key) {
        var value = values.get(key);
        if (value == null || !value.expiresAt().isAfter(Instant.now())) {
            values.remove(key);
            return null;
        }
        return value.value();
    }

    synchronized void put(K key, V value) {
        values.put(key, new Entry<>(value, Instant.now().plusSeconds(ttlSeconds)));
        if (values.size() > limit) {
            values.pollFirstEntry();
        }
    }
}
