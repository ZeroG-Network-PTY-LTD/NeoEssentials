package com.zerog.neoessentials.storage;

import java.io.IOException;

/**
 * A read from the {@link DataStore} failed, so what the collection holds is unknown. This is
 * never the same as "empty": code that imports or loads data must stop instead of carrying on
 * as if there were no records.
 */
public class StoreReadException extends IOException {
    public StoreReadException(String message) { super(message); }
    public StoreReadException(String message, Throwable cause) { super(message, cause); }
}
