package com.ggrgg.simpleinfinistorage.storage;

/** Game-side facts a selector needs without giving the selector access to storage internals. */
public interface SelectorContext {
    boolean matchesTag(String itemId, String tagId);
}
