package com.hutsko.luxmedreservator.watch;

import com.hutsko.luxmedreservator.config.WatchSettings;
import com.hutsko.luxmedreservator.luxmed.Dictionary;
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

    public Booker(LuxmedClient luxmed) {
        this.luxmed = luxmed;
    }

    public Outcome book(Slot slot, WatchSettings settings) {
        long serviceId = settings.serviceVariantId();
        String name = settings.serviceName();
        boolean poz = settings.servicePoz();
        if (name == null) {
            var svc = luxmed.service(serviceId);
            name = svc.map(Dictionary.Service::name).orElse("");
            poz = svc.map(Dictionary.Service::poz).orElse(false);
        }
        LockResult lock = luxmed.lockTerm(slot, serviceId, name, poz);
        if (!lock.ok()) {
            release(lock);
            return new Outcome.Skipped(lock.conflictedVisit()
                    ? "clashes with a visit you already have"
                    : "LuxMed refused to hold it " + lock.errors());
        }
        if (lock.price().compareTo(settings.maxPrice()) > 0) {
            release(lock);
            return new Outcome.Skipped("costs " + lock.price().toPlainString() + " PLN (limit "
                    + settings.maxPrice().toPlainString() + " PLN)");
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
