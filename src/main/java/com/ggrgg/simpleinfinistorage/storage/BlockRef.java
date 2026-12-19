package com.ggrgg.simpleinfinistorage.storage;

/** Best-effort location of a placed main block. Never used to decide whether a record exists. */
public record BlockRef(String dimension, int x, int y, int z) {
}
