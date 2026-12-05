package com.yubi.bond.risk;

/** The yield solver could not find or converge to a root. Reported per record, never silently. */
public final class SolverException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public SolverException(String message) {
        super(message);
    }
}
