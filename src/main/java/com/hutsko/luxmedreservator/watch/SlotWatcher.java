package com.hutsko.luxmedreservator.watch;

import com.hutsko.luxmedreservator.config.AutobookProperties;
import com.hutsko.luxmedreservator.config.WatchProperties;
import com.hutsko.luxmedreservator.luxmed.LuxmedClient;
import com.hutsko.luxmedreservator.luxmed.LuxmedException;
import com.hutsko.luxmedreservator.luxmed.MfaRequiredException;
import com.hutsko.luxmedreservator.luxmed.SearchQuery;
import com.hutsko.luxmedreservator.luxmed.Slot;
import com.hutsko.luxmedreservator.notify.Notifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Polls LuxMed at {@code pollInterval + random(pollJitter)} and reports new matching slots.
 * Stops itself after repeated auth failures, because LuxMed locks accounts that keep hammering it.
 */
@Component
@ConditionalOnProperty(name = "app.mode", havingValue = "watch", matchIfMissing = true)
public class SlotWatcher {

    private static final Logger log = LoggerFactory.getLogger(SlotWatcher.class);
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("EEE dd.MM HH:mm");
    private static final int MAX_AUTH_FAILURES = 2;

    private final LuxmedClient luxmed;
    private final Notifier notifier;
    private final WatchProperties watch;
    private final TaskScheduler scheduler;
    private final Booker booker;
    private final AutobookProperties autobook;
    private final Clock clock;
    private final Set<String> seen = new HashSet<>();
    private int authFailures;
    private volatile boolean stopped;

    public SlotWatcher(LuxmedClient luxmed, Notifier notifier, WatchProperties watch, TaskScheduler scheduler,
                       Booker booker, AutobookProperties autobook) {
        this.luxmed = luxmed;
        this.notifier = notifier;
        this.watch = watch;
        this.scheduler = scheduler;
        this.booker = booker;
        this.autobook = autobook;
        this.clock = Clock.systemDefaultZone();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!watch.configured()) {
            log.error("WATCH_CITY_ID and WATCH_SERVICE_VARIANT_ID must be set. Run once with APP_MODE=dictionary to find them.");
            return;
        }
        notifier.send("LuxMed watcher started: " + describe());
        scheduleNext(Duration.ofSeconds(3));
    }

    void poll() {
        if (stopped) return;
        try {
            LocalDate today = LocalDate.now(clock);
            SearchQuery q = new SearchQuery(watch.cityId(), watch.serviceVariantId(), watch.facilityIds(),
                    watch.doctorIds(), watch.effectiveDateFrom(today), watch.effectiveDateTo(today));
            List<Slot> matching = SlotFilter.apply(luxmed.searchSlots(q), watch, LocalDateTime.now(clock));
            authFailures = 0;
            List<Slot> fresh = matching.stream().filter(s -> seen.add(s.key())).toList();
            log.info("Poll done: {} matching, {} new", matching.size(), fresh.size());
            if (!fresh.isEmpty()) {
                if (autobook.enabled() && tryBook(fresh)) {
                    stopped = true; // goal reached: one visit per watcher
                    return;
                }
                notifier.send(format(fresh));
            }
        } catch (MfaRequiredException e) {
            stopped = true;
            notifier.send("LuxMed watcher STOPPED: " + e.getMessage());
            return;
        } catch (LuxmedException e) {
            if (e.isAuthProblem()) {
                authFailures++;
                luxmed.logout();
                log.warn("Auth problem #{}: {}", authFailures, e.getMessage());
                if (authFailures >= MAX_AUTH_FAILURES) {
                    stopped = true;
                    notifier.send("LuxMed watcher STOPPED: login keeps failing (" + e.getMessage()
                            + "). Check the password or whether the account is locked, then restart.");
                    return;
                }
            } else {
                log.warn("Poll failed: {}", e.getMessage());
            }
        } catch (Exception e) {
            log.error("Unexpected poll failure", e);
        }
        scheduleNext(watch.pollInterval());
    }

    /** Tries the new slots earliest-first; returns true once one is booked. */
    private boolean tryBook(List<Slot> slots) {
        for (Slot slot : slots) {
            try {
                switch (booker.book(slot)) {
                    case Booker.Outcome.Booked b -> {
                        notifier.send("BOOKED: " + slot.start().format(FMT) + " - " + slot.doctorName()
                                + " @ " + slot.clinicName() + " (reservation " + b.reservationId() + ").\n"
                                + "Watcher stopped. Check it in the LuxMed app.");
                        return true;
                    }
                    case Booker.Outcome.Skipped s -> {
                        log.info("Not booking {}: {}", slot.key(), s.reason());
                        notifier.send("Found but NOT booked (" + s.reason() + "): " + slot.start().format(FMT)
                                + " - " + slot.doctorName() + " @ " + slot.clinicName());
                    }
                }
            } catch (LuxmedException e) {
                if (e.isAuthProblem()) throw e;
                log.warn("Booking {} failed: {}", slot.key(), e.getMessage());
                notifier.send("Booking failed (" + e.getMessage() + "): " + slot.start().format(FMT)
                        + " - " + slot.doctorName());
            }
        }
        return false;
    }

    private void scheduleNext(Duration base) {
        long jitterMs = watch.pollJitter().toMillis();
        Duration delay = base.plusMillis(jitterMs > 0 ? ThreadLocalRandom.current().nextLong(jitterMs) : 0);
        scheduler.schedule(this::poll, Instant.now().plus(delay));
    }

    private String describe() {
        return "service " + watch.serviceVariantId() + ", city " + watch.cityId()
                + (watch.facilityIds().isEmpty() ? "" : ", clinics " + watch.facilityIds())
                + (watch.doctorIds().isEmpty() ? "" : ", doctors " + watch.doctorIds())
                + ", " + watch.timeOfDay()
                + ", every ~" + watch.pollInterval().toMinutes() + " min"
                + (autobook.enabled() ? ", AUTO-BOOK up to " + autobook.maxPrice().toPlainString() + " PLN" : ", notify only");
    }

    static String format(List<Slot> slots) {
        StringBuilder sb = new StringBuilder("New LuxMed slot(s):\n");
        slots.stream().limit(10).forEach(s -> sb.append("• ").append(s.start().format(FMT))
                .append(" - ").append(s.doctorName())
                .append(" @ ").append(s.clinicName()).append('\n'));
        if (slots.size() > 10) sb.append("…and ").append(slots.size() - 10).append(" more\n");
        sb.append("Book: https://portalpacjenta.luxmed.pl");
        return sb.toString();
    }
}
