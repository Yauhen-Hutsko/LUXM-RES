package com.hutsko.luxmedreservator.luxmed;

import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.List;

/**
 * Outcome of {@code Reservation/LockTerm}: LuxMed holds the slot for a short time under a temporary id.
 *
 * @param price          highest valuation price; 0 means covered by the medical package
 * @param valuation      the valuation object to send back on confirm (may be null)
 * @param conflictedVisit true when LuxMed reports a clash with an existing visit
 */
public record LockResult(long temporaryReservationId, BigDecimal price, JsonNode valuation,
                         boolean conflictedVisit, List<String> errors) {

    public boolean ok() {
        return temporaryReservationId > 0 && errors.isEmpty() && !conflictedVisit;
    }
}
