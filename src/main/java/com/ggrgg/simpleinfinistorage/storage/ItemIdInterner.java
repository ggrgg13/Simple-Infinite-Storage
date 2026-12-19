package com.ggrgg.simpleinfinistorage.storage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Compact handles for item ids. Strings are kept once per loaded engine, while directory entries
 * and selector indexes store a four-byte handle instead of a reference to the id text.
 */
public final class ItemIdInterner {
    private final Map<String, Integer> handles = new HashMap<>();
    private final List<String> names = new ArrayList<>();

    public int intern(String itemId) {
        Integer existing = handles.get(itemId);
        if (existing != null) {
            return existing;
        }
        int handle = names.size();
        names.add(itemId);
        handles.put(itemId, handle);
        return handle;
    }

    /** Returns the existing handle, or -1 when the item id has never been stored. */
    public int handleOf(String itemId) {
        Integer existing = handles.get(itemId);
        return existing == null ? -1 : existing;
    }

    public String name(int handle) {
        return names.get(handle);
    }

    public int size() {
        return names.size();
    }
}
