package com.hutsko.luxmedreservator.watch;

import com.hutsko.luxmedreservator.config.AutobookProperties;
import com.hutsko.luxmedreservator.config.WatchProperties;
import com.hutsko.luxmedreservator.luxmed.LockResult;
import com.hutsko.luxmedreservator.luxmed.LuxmedClient;
import com.hutsko.luxmedreservator.luxmed.Slot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Books a slot the way the web UI does: LockTerm (hold) → price check → Confirm.
 * A held slot that we decide not to book (too expensive, conflict, error) is released right away.
 */
@Component
public class Booker {

    private static final Logger log = LoggerFactory.getLogger(Booker.class);

    public sealed interface Outcome {
        record Booked(long reservationId) implements Outcome {}
        record Skipped(String reason) implements Outcome {}
    }

    private final LuxmedClient luxmed;
    private final AutobookProperties autobook;
    private final WatchProperties watch;
    private String serviceName;

    public Booker(LuxmedClient luxmed, AutobookProperties autobook, WatchProperties watch) {
        this.luxmed = luxmed;
        this.autobook = autobook;
        this.watch = watch;
    }

    public Outcome book(Slot slot) {
        long serviceId = watch.serviceVariantId();
        if (serviceName == null) {
            serviceName = java.util.Objects.requireNonNullElse(luxmed.serviceName(serviceId), "");
        }
        LockResult lock = luxmed.lockTerm(slot, serviceId, serviceName);
        if (!lock.ok()) {
            release(lock);
            return new Outcome.Skipped(lock.conflictedVisit()
                    ? "clashes with a visit you already have"
                    : "LuxMed refused to hold it " + lock.errors());
        }
        if (lock.price().compareTo(autobook.maxPrice()) > 0) {
            release(lock);
            return new Outcome.Skipped("costs " + lock.price().toPlainString() + " PLN (limit "
                    + autobook.maxPrice().toPlainString() + " PLN)");
        }
        try {
            return new Outcome.Booked(luxmed.confirm(slot, serviceId, lock));
        } catch (RuntimeException e) {
            release(lock);
            throw e;
        }
    }

    private void release(LockResult lock) {
        if (lock.temporaryReservationId() <= 0) return;
        try {
            luxmed.releaseTerm(lock.temporaryReservationId());
        } catch (RuntimeException e) {
            log.warn("Could not release held slot {}: {}", lock.temporaryReservationId(), e.getMessage());
        }
    }
}
