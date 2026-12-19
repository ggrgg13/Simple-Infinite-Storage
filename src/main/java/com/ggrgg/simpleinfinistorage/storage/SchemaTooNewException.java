package com.ggrgg.simpleinfinistorage.storage;

import java.sql.SQLException;

/** A newer mod wrote this save. It is refused without altering the database. */
public final class SchemaTooNewException extends SQLException {
    public SchemaTooNewException(int found, int supported) {
        super("database schema " + found + " is newer than supported schema " + supported);
    }
}
