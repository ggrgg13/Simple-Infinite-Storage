package com.ggrgg.simpleinfinistorage.storage;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bounded hot cache of full canonical keys. Boundedness is what keeps the directory compact:
 * only recently materialised or confirmed keys live here, everything else stays on disk.
 */
final class KeyCache {
    private final int capacity;
    private final LinkedHashMap<Long, byte[]> entries;

    KeyCache(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("cache capacity must be positive");
        }
        this.capacity = capacity;
        this.entries = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, byte[]> eldest) {
                return size() > KeyCache.this.capacity;
            }
        };
    }

    synchronized byte[] get(long keyId) {
        return entries.get(keyId);
    }

    synchronized void put(long keyId, byte[] bytes) {
        entries.put(keyId, bytes.clone());
    }

    synchronized boolean contains(long keyId) {
        return entries.containsKey(keyId);
    }

    synchronized int size() {
        return entries.size();
    }

    synchronized int capacity() {
        return capacity;
    }
}
