package com.hutsko.luxmedreservator.watch;

import com.hutsko.luxmedreservator.config.WatchProperties;
import com.hutsko.luxmedreservator.config.WatchSettings;
import com.hutsko.luxmedreservator.config.WatchState;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Polls LuxMed at {@code pollInterval + random(pollJitter)} while the watch is active and reports or books
 * new matching slots. Settings are read fresh on every poll, so Telegram changes apply on the next round.
 * Pauses itself after repeated auth failures, because LuxMed locks accounts that keep hammering it.
 */
@Component
@ConditionalOnProperty(name = "app.mode", havingValue = "watch", matchIfMissing = true)
public class SlotWatcher {

    private static final Logger log = LoggerFactory.getLogger(SlotWatcher.class);
    static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("EEE dd.MM HH:mm");
    private static final int MAX_AUTH_FAILURES = 2;

    private final LuxmedClient luxmed;
    private final Notifier notifier;
    private final WatchProperties polling;
    private final WatchState state;
    private final TaskScheduler scheduler;
    private final Booker booker;
    private final Clock clock = Clock.systemDefaultZone();
    private final Set<String> seen = ConcurrentHashMap.newKeySet();
    private volatile int authFailures;
    private volatile Instant lastPoll;
    private volatile String lastResult = "not polled yet";

    public SlotWatcher(LuxmedClient luxmed, Notifier notifier, WatchProperties polling, WatchState state,
                       TaskScheduler scheduler, Booker booker) {
        this.luxmed = luxmed;
        this.notifier = notifier;
        this.polling = polling;
        this.state = state;
        this.scheduler = scheduler;
        this.booker = booker;
        state.onChange(s -> {
            seen.clear();          // new criteria: report everything that matches again
            authFailures = 0;
        });
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        WatchSettings s = state.get();
        if (!s.configured()) {
            notifier.send("LuxMed bot is up. Send /start to set up what to look for.");
        } else {
            notifier.send("LuxMed bot is up and " + (s.active() ? "watching." : "paused (send /go to start).")
                    + " Send /status for details.");
        }
        scheduleNext(Duration.ofSeconds(3));
    }

    public String lastCheck() {
        return (lastPoll == null ? "not yet" : lastPoll.atZone(clock.getZone()).format(FMT)) + " (" + lastResult + ")";
    }

    public String status() {
        WatchSettings s = state.get();
        return (s.active() && s.configured() ? "ACTIVE" : "PAUSED") + "\n" + describe(s)
                + "\nLast check: " + (lastPoll == null ? "never" : lastPoll.atZone(clock.getZone()).format(FMT))
                + " - " + lastResult;
    }

    void poll() {
        try {
            WatchSettings s = state.get();
            if (s.active() && s.configured()) {
                pollOnce(s);
            }
        } catch (Exception e) {
            log.error("Unexpected poll failure", e);
        } finally {
            scheduleNext(polling.pollInterval());
        }
    }

    private void pollOnce(WatchSettings s) {
        try {
            LocalDate today = LocalDate.now(clock);
            SearchQuery q = new SearchQuery(s.cityId(), s.serviceVariantId(), s.facilityIds(), s.doctorIds(),
                    s.effectiveDateFrom(today), s.effectiveDateTo(today));
            List<Slot> matching = SlotFilter.apply(luxmed.searchSlots(q), s, LocalDateTime.now(clock));
            authFailures = 0;
            lastPoll = Instant.now();
            List<Slot> fresh = matching.stream().filter(slot -> seen.add(slot.key())).toList();
            lastResult = matching.size() + " matching, " + fresh.size() + " new";
            log.info("Poll done: {}", lastResult);
            if (fresh.isEmpty()) return;
            Map<String, String> notBooked = new HashMap<>();
            if (s.autobook() && tryBook(fresh, s, notBooked)) {
                state.update(x -> x.withActive(false)); // goal reached: pause until the next /go
                return;
            }
            notifier.send(format(fresh, notBooked));
        } catch (MfaRequiredException e) {
            pause("LuxMed watcher PAUSED: " + e.getMessage());
        } catch (LuxmedException e) {
            lastPoll = Instant.now();
            lastResult = "error: " + e.getMessage();
            if (!e.isAuthProblem()) {
                log.warn("Poll failed: {}", e.getMessage());
                return;
            }
            authFailures++;
            luxmed.logout();
            log.warn("Auth problem #{}: {}", authFailures, e.getMessage());
            if (authFailures >= MAX_AUTH_FAILURES) {
                pause("LuxMed watcher PAUSED: login keeps failing (" + e.getMessage()
                        + "). Check the password or whether the account is locked, then send /go.");
            }
        }
    }

    private void pause(String message) {
        state.update(x -> x.withActive(false));
        notifier.send(message);
    }

    /**
     * Tries the new slots earliest-first; returns true once one is booked.
     * Reasons for slots it could not book go into {@code notBooked} and end up in one summary message.
     */
    private boolean tryBook(List<Slot> slots, WatchSettings s, Map<String, String> notBooked) {
        for (Slot slot : slots) {
            try {
                switch (booker.book(slot, s)) {
                    case Booker.Outcome.Booked b -> {
                        notifier.send("BOOKED: " + line(slot) + " (reservation " + b.reservationId() + ").\n"
                                + "I've paused watching. You'll find the visit in the LuxMed app. Send /go to look for another one.");
                        return true;
                    }
                    case Booker.Outcome.Skipped sk -> {
                        log.info("Not booking {}: {}", slot.key(), sk.reason());
                        notBooked.put(slot.key(), sk.reason());
                    }
                }
            } catch (LuxmedException e) {
                if (e.isAuthProblem()) throw e;
                log.warn("Booking {} failed: {}", slot.key(), e.getMessage());
                notBooked.put(slot.key(), "booking failed: " + e.getMessage());
            }
        }
        return false;
    }

    private void scheduleNext(Duration base) {
        long jitterMs = polling.pollJitter().toMillis();
        Duration delay = base.plusMillis(jitterMs > 0 ? ThreadLocalRandom.current().nextLong(jitterMs) : 0);
        scheduler.schedule(this::poll, Instant.now().plus(delay));
    }

    static String describe(WatchSettings s) {
        LocalDate today = LocalDate.now();
        return "service " + (s.serviceName() != null ? s.serviceName() + " (" + s.serviceVariantId() + ")" : s.serviceVariantId())
                + "\nclinics: " + (s.facilityIds().isEmpty() ? "any" : s.facilityIds())
                + "\ndoctors: " + (s.doctorIds().isEmpty() ? "any" : s.doctorIds())
                + "\ndates: " + s.effectiveDateFrom(today) + " .. " + s.effectiveDateTo(today)
                + "\ntime: " + s.timeOfDay()
                + "\n" + (s.autobook() ? "auto-book ON (max " + s.maxPrice().toPlainString() + " PLN)" : "auto-book OFF (alerts only)");
    }

    static String line(Slot s) {
        return s.start().format(FMT) + " - " + s.doctorName() + " @ " + s.clinicName();
    }

    static String format(List<Slot> slots, Map<String, String> notBooked) {
        StringBuilder sb = new StringBuilder(notBooked.isEmpty() ? "New LuxMed slot(s):\n"
                : "New LuxMed slot(s) - I did NOT book these:\n");
        slots.stream().limit(10).forEach(s -> {
            sb.append("• ").append(line(s));
            String why = notBooked.get(s.key());
            if (why != null) sb.append("\n   ↳ ").append(why);
            sb.append('\n');
        });
        if (slots.size() > 10) sb.append("…and ").append(slots.size() - 10).append(" more\n");
        sb.append("Book: https://portalpacjenta.luxmed.pl");
        return sb.toString();
    }
}
