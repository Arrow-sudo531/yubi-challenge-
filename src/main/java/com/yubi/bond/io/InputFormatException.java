package com.yubi.bond.io;

/**
 * A whole input file is unusable (unreadable, not CSV/JSON, bad header, unknown columns).
 * Per-record problems never raise this; they become per-record errors.
 */
public class InputFormatException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public InputFormatException(String message) {
        super(message);
    }

    public InputFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
