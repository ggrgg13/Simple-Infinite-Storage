package com.ggrgg.simpleinfinistorage.storage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Compact in-memory directory of one loaded record. It holds fingerprints, key handles, amounts
 * and an item-id grouping. Full canonical key bytes are deliberately absent; exact confirmation
 * goes through the bounded {@link KeyCache}. Mutated only by the server-authoritative engine.
 */
final class Directory {
    static final class Entry {
        final long keyId;
        final Fingerprint fingerprint;
        long amount;
        final int itemGroup;
        Entry nextWithSameFingerprint;
        int orderIndex;
        int groupIndex;

        Entry(long keyId, Fingerprint fingerprint, long amount, int itemGroup) {
            this.keyId = keyId;
            this.fingerprint = fingerprint;
            this.amount = amount;
            this.itemGroup = itemGroup;
        }
    }

    record Find(Entry entry, boolean cold, long coldKeyId) {
        static Find found(Entry entry) {
            return new Find(entry, false, 0L);
        }

        static Find coldMiss(long keyId) {
            return new Find(null, true, keyId);
        }

        static Find absent() {
            return new Find(null, false, 0L);
        }
    }

    private final Map<Fingerprint, Entry> byFingerprint = new HashMap<>();
    private final Map<Long, Entry> byKey = new HashMap<>();
    private final Map<Integer, ArrayList<Entry>> byItemGroup = new HashMap<>();
    private final ArrayList<Entry> ordered = new ArrayList<>();

    /**
     * Finds the exact entry for canonical bytes. A cached candidate is always compared in full.
     * A cold candidate whose bytes are not resident yields a cold miss, never a false match and
     * never a claim that the type is absent.
     */
    Find find(Fingerprint fingerprint, byte[] canonical, KeyCache cache) {
        Entry candidate = byFingerprint.get(fingerprint);
        long coldId = 0L;
        boolean cold = false;
        while (candidate != null) {
            byte[] stored = cache.get(candidate.keyId);
            if (stored == null) {
                if (!cold) {
                    cold = true;
                    coldId = candidate.keyId;
                }
            } else if (java.util.Arrays.equals(stored, canonical)) {
                return Find.found(candidate);
            }
            candidate = candidate.nextWithSameFingerprint;
        }
        return cold ? Find.coldMiss(coldId) : Find.absent();
    }

    Entry add(long keyId, Fingerprint fingerprint, int itemGroup) {
        if (byKey.containsKey(keyId)) {
            throw new IllegalStateException("duplicate key handle " + keyId);
        }
        Entry entry = new Entry(keyId, fingerprint, 0L, itemGroup);
        Entry oldHead = byFingerprint.get(fingerprint);
        entry.nextWithSameFingerprint = oldHead;
        byFingerprint.put(fingerprint, entry);
        byKey.put(keyId, entry);
        ArrayList<Entry> group = byItemGroup.computeIfAbsent(itemGroup, ignored -> new ArrayList<>());
        entry.groupIndex = group.size();
        group.add(entry);
        entry.orderIndex = ordered.size();
        ordered.add(entry);
        return entry;
    }

    Entry get(long keyId) {
        return byKey.get(keyId);
    }

    boolean isEmpty() {
        return byKey.isEmpty();
    }

    int size() {
        return byKey.size();
    }

    List<Entry> entriesInOrder() {
        return Collections.unmodifiableList(ordered);
    }

    List<Entry> entriesForItemGroup(int itemGroup) {
        ArrayList<Entry> group = byItemGroup.get(itemGroup);
        return group == null ? List.of() : Collections.unmodifiableList(group);
    }

    void remove(Entry entry) {
        if (byKey.get(entry.keyId) != entry) {
            throw new IllegalStateException("entry is not in this directory");
        }
        byKey.remove(entry.keyId);
        Entry previous = null;
        Entry cursor = byFingerprint.get(entry.fingerprint);
        while (cursor != null) {
            if (cursor == entry) {
                if (previous == null) {
                    if (cursor.nextWithSameFingerprint == null) {
                        byFingerprint.remove(entry.fingerprint);
                    } else {
                        byFingerprint.put(entry.fingerprint, cursor.nextWithSameFingerprint);
                    }
                } else {
                    previous.nextWithSameFingerprint = cursor.nextWithSameFingerprint;
                }
                break;
            }
            previous = cursor;
            cursor = cursor.nextWithSameFingerprint;
        }
        removeFromOrder(entry.orderIndex);
        ArrayList<Entry> group = byItemGroup.get(entry.itemGroup);
        if (group != null) {
            removeFromGroup(group, entry.groupIndex);
            if (group.isEmpty()) {
                byItemGroup.remove(entry.itemGroup);
            }
        }
    }

    private void removeFromOrder(int index) {
        int lastIndex = ordered.size() - 1;
        Entry last = ordered.remove(lastIndex);
        if (index != lastIndex) {
            ordered.set(index, last);
            last.orderIndex = index;
        }
    }

    private static void removeFromGroup(ArrayList<Entry> group, int index) {
        int lastIndex = group.size() - 1;
        Entry last = group.remove(lastIndex);
        if (index != lastIndex) {
            group.set(index, last);
            last.groupIndex = index;
        }
    }
}
