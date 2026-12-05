package com.yubi.bond.engine;

import com.yubi.bond.instrument.Bond;
import java.time.LocalDate;
import java.util.Objects;

/**
 * One input record after parsing: either a valid pricing request or the reason it was rejected.
 * Records keep their input position so output order and error messages refer to the source.
 */
public sealed interface BondRecord permits BondRecord.Valid, BondRecord.Invalid {

    /** Position in the input (0-based), defines output order. */
    int index();

    /** Identifier from the input, or {@code "<line N>"} if it could not be read. */
    String id();

    /** Source line number (1-based; for JSON input, the array element number). */
    int line();

    record Valid(int index, String id, int line, Bond bond, LocalDate settlement, Quote quote)
            implements BondRecord {
        public Valid {
            Objects.requireNonNull(bond, "bond");
            Objects.requireNonNull(settlement, "settlement");
            Objects.requireNonNull(quote, "quote");
        }
    }

    record Invalid(int index, String id, int line, ErrorCode code, String message) implements BondRecord {
    }
}
